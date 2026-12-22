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
import dev.slne.surf.imp.microservice.db.repository.OperationRepository
import dev.slne.surf.imp.microservice.db.repository.OperationRepository.Record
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
        val received = if (schedule.open) GiftRepository.countOpenForRecipient(player) else 0
        return GiftOverview(GiftRepository.countBySender(player).toInt(), received.toInt(), schedule)
    }

    override suspend fun findSent(sender: UUID): List<Gift> = GiftRepository.findBySender(sender)

    override suspend fun findCollectable(recipient: UUID): List<ReceivedGift> =
        if (schedule.isOpen()) {
            GiftRepository.findOpenForRecipient(recipient).map(GiftRules::toReceived)
        } else {
            emptyList()
        }

    override suspend fun hasGifted(sender: UUID, recipient: UUID): Boolean = GiftRepository.exists(sender, recipient)

    override suspend fun receivedCounts(): Map<UUID, Int> = GiftRepository.countByRecipient()

    override suspend fun create(
        operationId: UUID,
        sender: UUID,
        senderName: String,
        recipient: UUID,
        recipientName: String,
        items: ByteArray,
        itemCount: Int,
        anonymous: Boolean,
        message: String,
    ): CreateGiftResult = once(
        operationId,
        replay = { record ->
            when (record.outcome) {
                SUCCESS -> CreateGiftResult.Success(checkNotNull(record.giftId))
                "AlreadyGifted" -> CreateGiftResult.AlreadyGifted
                "SelfGift" -> CreateGiftResult.SelfGift
                "Empty" -> CreateGiftResult.Empty
                "TooLarge" -> CreateGiftResult.TooLarge
                "Ended" -> CreateGiftResult.Ended
                else -> CreateGiftResult.InvalidName
            }
        },
        record = { result ->
            when (result) {
                is CreateGiftResult.Success -> Record(SUCCESS, result.giftId)
                CreateGiftResult.AlreadyGifted -> Record("AlreadyGifted", null)
                CreateGiftResult.SelfGift -> Record("SelfGift", null)
                CreateGiftResult.Empty -> Record("Empty", null)
                CreateGiftResult.TooLarge -> Record("TooLarge", null)
                CreateGiftResult.InvalidName -> Record("InvalidName", null)
                CreateGiftResult.Ended -> Record("Ended", null)
            }
        },
    ) {
        val refused = GiftRules.checkCreate(sender, senderName, recipient, recipientName, items)
        when {
            refused != null -> refused
            schedule.hasEnded() -> CreateGiftResult.Ended
            GiftRepository.exists(sender, recipient) -> CreateGiftResult.AlreadyGifted
            else -> CreateGiftResult.Success(
                GiftRepository.insert(
                    sender, senderName, recipient, recipientName, items, itemCount, anonymous,
                    GiftRules.normalizeMessage(message),
                ).id,
            )
        }
    }

    override suspend fun beginEdit(giftId: ULong, sender: UUID): BeginEditResult = GiftWriteLock.withLock {
        suspendTransaction {
            val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction BeginEditResult.NotFound
            if (gift.sender != sender) return@suspendTransaction BeginEditResult.NotFound
            if (gift.collected) return@suspendTransaction BeginEditResult.AlreadyCollected
            val now = clock.now()
            if (lock.isActive(now)) return@suspendTransaction BeginEditResult.Busy
            val items = GiftRepository.findItems(giftId) ?: return@suspendTransaction BeginEditResult.NotFound

            val token = UUID.randomUUID()
            GiftRepository.updateLock(giftId, token, GiftRules.lockUntil(now))
            BeginEditResult.Success(gift, items, token)
        }
    }

    override suspend fun refreshEdit(giftId: ULong, lockToken: UUID): Boolean = GiftWriteLock.withLock {
        suspendTransaction {
            val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@suspendTransaction false
            if (gift.collected || !lock.isHeldBy(lockToken)) return@suspendTransaction false
            if (schedule.hasEnded()) {
                // Nothing can be saved anymore, so an editor left open must not keep the recipient waiting.
                GiftRepository.updateLock(giftId, null, null)
                return@suspendTransaction false
            }
            GiftRepository.updateLock(giftId, lockToken, GiftRules.lockUntil(clock.now()))
            true
        }
    }

    override suspend fun saveEdit(
        operationId: UUID,
        giftId: ULong,
        lockToken: UUID,
        items: ByteArray,
        itemCount: Int,
        anonymous: Boolean,
        message: String,
    ): SaveGiftResult = once(
        operationId,
        replay = { record ->
            when (record.outcome) {
                SUCCESS -> SaveGiftResult.Saved
                "Empty" -> SaveGiftResult.Empty
                "TooLarge" -> SaveGiftResult.TooLarge
                "Ended" -> SaveGiftResult.Ended
                else -> SaveGiftResult.LockLost
            }
        },
        record = { result ->
            when (result) {
                SaveGiftResult.Saved -> Record(SUCCESS, giftId)
                SaveGiftResult.Empty -> Record("Empty", giftId)
                SaveGiftResult.TooLarge -> Record("TooLarge", giftId)
                SaveGiftResult.LockLost -> Record("LockLost", giftId)
                SaveGiftResult.Ended -> Record("Ended", giftId)
            }
        },
    ) {
        val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@once SaveGiftResult.LockLost
        if (gift.collected || !lock.isHeldBy(lockToken)) return@once SaveGiftResult.LockLost
        if (schedule.hasEnded()) {
            GiftRepository.updateLock(giftId, null, null)
            return@once SaveGiftResult.Ended
        }
        when (GiftRules.checkContent(items)) {
            ContentProblem.EMPTY -> SaveGiftResult.Empty
            ContentProblem.TOO_LARGE -> SaveGiftResult.TooLarge
            null -> {
                GiftRepository.updateContent(giftId, items, itemCount, anonymous, GiftRules.normalizeMessage(message))
                SaveGiftResult.Saved
            }
        }
    }

    override suspend fun withdraw(operationId: UUID, giftId: ULong, lockToken: UUID): WithdrawGiftResult = once(
        operationId,
        replay = { if (it.outcome == SUCCESS) WithdrawGiftResult.Withdrawn else WithdrawGiftResult.LockLost },
        record = { Record(if (it == WithdrawGiftResult.Withdrawn) SUCCESS else "LockLost", giftId) },
    ) {
        val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@once WithdrawGiftResult.LockLost
        if (gift.collected || !lock.isHeldBy(lockToken)) return@once WithdrawGiftResult.LockLost
        GiftRepository.delete(giftId)
        WithdrawGiftResult.Withdrawn
    }

    override suspend fun collect(operationId: UUID, giftId: ULong, recipient: UUID): CollectGiftResult = once(
        operationId,
        replay = { record ->
            when (record.outcome) {
                // A collected gift is never changed or deleted, so the answer can be built again.
                SUCCESS -> checkNotNull(GiftRepository.findWithLock(giftId)).first.toCollected()
                "NotOpen" -> CollectGiftResult.NotOpen
                "Busy" -> CollectGiftResult.Busy
                else -> CollectGiftResult.NotFound
            }
        },
        record = { result ->
            when (result) {
                is CollectGiftResult.Success -> Record(SUCCESS, giftId)
                CollectGiftResult.NotOpen -> Record("NotOpen", giftId)
                CollectGiftResult.Busy -> Record("Busy", giftId)
                CollectGiftResult.NotFound -> Record("NotFound", giftId)
            }
        },
    ) {
        // Inside the write lock: the date cannot be cleared between this check and the write.
        if (!schedule.isOpen()) return@once CollectGiftResult.NotOpen
        val (gift, lock) = GiftRepository.findWithLock(giftId) ?: return@once CollectGiftResult.NotFound
        if (gift.recipient != recipient || gift.collected) return@once CollectGiftResult.NotFound
        val now = clock.now()
        if (lock.isActive(now)) return@once CollectGiftResult.Busy
        if (!GiftRepository.markCollected(giftId, now)) return@once CollectGiftResult.NotFound
        gift.toCollected()
    }

    override suspend fun findPackage(giftId: ULong, recipient: UUID): OpenGiftResult = suspendTransaction {
        val gift = GiftRepository.findWithLock(giftId)?.first
        if (gift == null || !GiftRules.canUnwrap(gift, recipient)) OpenGiftResult.NotFound else gift.toContents()
    }

    override suspend fun openPackage(operationId: UUID, giftId: ULong, recipient: UUID): OpenGiftResult = once(
        operationId,
        replay = { record ->
            if (record.outcome == SUCCESS) {
                checkNotNull(GiftRepository.findWithLock(giftId)).first.toContents()
            } else {
                OpenGiftResult.NotFound
            }
        },
        record = { Record(if (it is OpenGiftResult.Success) SUCCESS else "NotFound", giftId) },
    ) {
        val gift = GiftRepository.findWithLock(giftId)?.first
        when {
            gift == null || !GiftRules.canUnwrap(gift, recipient) -> OpenGiftResult.NotFound
            !GiftRepository.markOpened(giftId, clock.now()) -> OpenGiftResult.NotFound
            else -> gift.toContents()
        }
    }

    /**
     * Applies [apply] unless [operationId] was handled before; then [replay] rebuilds the first answer. The
     * change and the record of its outcome are committed together.
     */
    private suspend fun <T> once(
        operationId: UUID,
        replay: suspend (Record) -> T,
        record: (T) -> Record,
        apply: suspend () -> T,
    ): T = GiftWriteLock.withLock {
        suspendTransaction {
            val previous = OperationRepository.find(operationId)
            if (previous != null) {
                replay(previous)
            } else {
                apply().also { OperationRepository.insert(operationId, record(it)) }
            }
        }
    }

    private fun Gift.toCollected() = CollectGiftResult.Success(
        senderName = senderName.takeUnless { anonymous },
        sender = sender,
        recipientName = recipientName,
    )

    private suspend fun Gift.toContents() = OpenGiftResult.Success(
        checkNotNull(GiftRepository.findItems(id)),
        senderName.takeUnless { anonymous },
        message,
    )

    private companion object {
        const val SUCCESS = "Success"
    }
}
