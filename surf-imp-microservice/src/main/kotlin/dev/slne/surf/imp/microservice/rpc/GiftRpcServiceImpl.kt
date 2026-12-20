package dev.slne.surf.imp.microservice.rpc

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftOverview
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import dev.slne.surf.imp.core.rpc.GiftRpcService
import dev.slne.surf.imp.microservice.db.repository.GiftRepository
import dev.slne.surf.imp.microservice.logic.GiftRules
import dev.slne.surf.imp.microservice.logic.GiftRules.ContentProblem
import dev.slne.surf.imp.microservice.logic.ImpClock
import java.util.UUID

/**
 * Microservice side of [GiftRpcService]: combines [GiftRules] with [GiftRepository]. Every write runs under
 * [GiftWriteLock], so checking a lock and acting on it cannot interleave with another write.
 */
class GiftRpcServiceImpl(private val clock: ImpClock, private val schedule: ScheduleRpcServiceImpl) : GiftRpcService {

    override suspend fun overview(player: UUID): GiftOverview {
        val schedule = schedule.getSchedule()
        val received = if (schedule.open) collectableNow(player) else emptyList()
        return GiftOverview(GiftRepository.findBySender(player), received, schedule)
    }

    override suspend fun findSent(sender: UUID): List<Gift> = GiftRepository.findBySender(sender)

    override suspend fun findCollectable(recipient: UUID): List<ReceivedGift> =
        if (schedule.isOpen()) collectableNow(recipient) else emptyList()

    private suspend fun collectableNow(recipient: UUID) =
        GiftRepository.findOpenForRecipient(recipient).map(GiftRules::toReceived)

    override suspend fun hasGifted(sender: UUID, recipient: UUID): Boolean = GiftRepository.exists(sender, recipient)

    override suspend fun create(
        sender: UUID,
        senderName: String,
        recipient: UUID,
        recipientName: String,
        items: ByteArray,
        anonymous: Boolean,
        message: String,
    ): CreateGiftResult {
        GiftRules.checkCreate(sender, senderName, recipient, recipientName, items)?.let { return it }
        return GiftWriteLock.withLock {
            suspendTransaction {
                if (GiftRepository.exists(sender, recipient)) return@suspendTransaction CreateGiftResult.AlreadyGifted
                val gift = GiftRepository.insert(
                    sender, senderName, recipient, recipientName, items, anonymous, GiftRules.normalizeMessage(message),
                )
                CreateGiftResult.Success(gift)
            }
        }
    }

    override suspend fun beginEdit(giftId: ULong, sender: UUID): BeginEditResult = GiftWriteLock.withLock {
        suspendTransaction {
            val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction BeginEditResult.NotFound
            if (gift.sender != sender) return@suspendTransaction BeginEditResult.NotFound
            if (gift.collected) return@suspendTransaction BeginEditResult.AlreadyCollected
            val now = clock.now()
            if (lock.isActive(now)) return@suspendTransaction BeginEditResult.Busy

            val token = UUID.randomUUID()
            GiftRepository.updateLock(giftId, token, GiftRules.lockUntil(now))
            BeginEditResult.Success(gift, token)
        }
    }

    override suspend fun refreshEdit(giftId: ULong, lockToken: UUID): Boolean = GiftWriteLock.withLock {
        suspendTransaction {
            val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction false
            if (gift.collected || !lock.isHeldBy(lockToken)) return@suspendTransaction false
            GiftRepository.updateLock(giftId, lockToken, GiftRules.lockUntil(clock.now()))
            true
        }
    }

    override suspend fun saveEdit(
        giftId: ULong,
        lockToken: UUID,
        items: ByteArray,
        anonymous: Boolean,
        message: String,
    ): SaveGiftResult =
        GiftWriteLock.withLock {
            suspendTransaction {
                val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction SaveGiftResult.LockLost
                if (gift.collected || !lock.isHeldBy(lockToken)) return@suspendTransaction SaveGiftResult.LockLost
                when (GiftRules.checkContent(items)) {
                    ContentProblem.EMPTY -> return@suspendTransaction SaveGiftResult.Empty
                    ContentProblem.TOO_LARGE -> return@suspendTransaction SaveGiftResult.TooLarge
                    null -> Unit
                }

                GiftRepository.updateContent(giftId, items, anonymous, GiftRules.normalizeMessage(message))
                val saved = GiftRepository.findWithLock(giftId)?.first ?: return@suspendTransaction SaveGiftResult.LockLost
                SaveGiftResult.Saved(saved)
            }
        }

    override suspend fun withdraw(giftId: ULong, lockToken: UUID): WithdrawGiftResult = GiftWriteLock.withLock {
        suspendTransaction {
            val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction WithdrawGiftResult.LockLost
            if (gift.collected || !lock.isHeldBy(lockToken)) return@suspendTransaction WithdrawGiftResult.LockLost
            GiftRepository.delete(giftId)
            WithdrawGiftResult.Withdrawn(gift)
        }
    }

    override suspend fun collect(giftId: ULong, recipient: UUID): CollectGiftResult {
        if (!schedule.isOpen()) return CollectGiftResult.NotOpen
        return GiftWriteLock.withLock {
            suspendTransaction {
                val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction CollectGiftResult.NotFound
                if (gift.recipient != recipient || gift.collected) return@suspendTransaction CollectGiftResult.NotFound
                val now = clock.now()
                if (lock.isActive(now)) return@suspendTransaction CollectGiftResult.Busy
                if (!GiftRepository.markCollected(giftId, now)) return@suspendTransaction CollectGiftResult.NotFound

                CollectGiftResult.Success(
                    senderName = gift.senderName.takeUnless { gift.anonymous },
                    sender = gift.sender,
                    recipientName = gift.recipientName,
                )
            }
        }
    }

    override suspend fun findPackage(giftId: ULong, recipient: UUID): OpenGiftResult = suspendTransaction {
        val gift = GiftRepository.findWithLock(giftId)?.first
        if (gift == null || !GiftRules.canUnwrap(gift, recipient)) OpenGiftResult.NotFound else gift.toContents()
    }

    override suspend fun openPackage(giftId: ULong, recipient: UUID): OpenGiftResult = GiftWriteLock.withLock {
        suspendTransaction {
            val gift = GiftRepository.findWithLock(giftId)?.first
            if (gift == null || !GiftRules.canUnwrap(gift, recipient)) return@suspendTransaction OpenGiftResult.NotFound
            if (!GiftRepository.markOpened(giftId, clock.now())) return@suspendTransaction OpenGiftResult.NotFound
            gift.toContents()
        }
    }

    private fun Gift.toContents() = OpenGiftResult.Success(items, senderName.takeUnless { anonymous }, message)
}
