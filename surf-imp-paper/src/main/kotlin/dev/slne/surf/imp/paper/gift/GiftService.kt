package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.plugin
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID

/**
 * Sending, changing, withdrawing and collecting gifts through the microservice. Items that do not end up in a
 * gift always go back to the player ([ItemReturn]), so nothing put into the editor is lost.
 */
object GiftService {

    private val log = logger()

    /** Stores a new gift for [recipient] with [items]; on any failure the items go back to [player]. */
    suspend fun send(
        player: Player,
        recipient: UUID,
        recipientName: String,
        items: List<ItemStack>,
        anonymous: Boolean,
        message: String,
        fallback: Location,
    ) {
        val bytes = GiftItems.encode(items)
        if (bytes.size > GiftLimits.MAX_ITEM_BYTES) {
            player.sendTranslated("imp.gift.too-large")
            return ItemReturn.giveLater(player, items, fallback)
        }

        val outcome = rpcCall { giftRpc.create(player.uniqueId, player.name, recipient, recipientName, bytes, anonymous, message) }
        if (outcome !is RpcOutcome.Ok) {
            player.sendTranslated("imp.common.unavailable")
            return ItemReturn.giveLater(player, items, fallback)
        }

        when (val result = outcome.value) {
            is CreateGiftResult.Success -> {
                player.sendTranslated(if (anonymous) "imp.gift.sent-anonymous" else "imp.gift.sent", "recipient" to recipientName)
                notifyRecipientNow(result.gift)
                return
            }
            CreateGiftResult.AlreadyGifted -> player.sendTranslated("imp.gift.already-gifted", "recipient" to recipientName)
            CreateGiftResult.SelfGift -> player.sendTranslated("imp.dialog.recipient.self")
            CreateGiftResult.Empty -> player.sendTranslated("imp.gift.empty")
            CreateGiftResult.TooLarge -> player.sendTranslated("imp.gift.too-large")
            CreateGiftResult.InvalidName -> player.sendTranslated("imp.common.error")
        }
        ItemReturn.giveLater(player, items, fallback)
    }

    /** A gift sent after the collect date reaches its recipient right away, if they are on this server. */
    private suspend fun notifyRecipientNow(gift: Gift) {
        val recipient = Bukkit.getPlayer(gift.recipient) ?: return
        val schedule = rpcCall { scheduleRpc.getSchedule() } as? RpcOutcome.Ok ?: return
        if (!schedule.value.open) return
        val received = ReceivedGift(gift.id, gift.senderName.takeUnless { gift.anonymous }, gift.items)
        GiftNotifier.received(recipient, listOf(received))
    }

    /**
     * Saves the editor contents of [gift], locked with [lockToken]. An emptied gift is withdrawn, and so is one
     * whose contents became too large, with the items going back.
     */
    suspend fun saveEdit(
        player: Player,
        gift: Gift,
        lockToken: UUID,
        items: List<ItemStack>,
        overflow: List<ItemStack>,
        anonymous: Boolean,
        fallback: Location,
    ) {
        // [overflow] did not fit into the editor and goes back whatever happens.
        val everything = items + overflow
        if (items.isEmpty()) return withdraw(player, gift, lockToken, everything, fallback, "imp.gift.withdrawn-empty")
        val bytes = GiftItems.encode(items)
        if (bytes.size > GiftLimits.MAX_ITEM_BYTES) {
            player.sendTranslated("imp.gift.too-large")
            return withdraw(player, gift, lockToken, everything, fallback)
        }

        val outcome = rpcCall { giftRpc.saveEdit(gift.id, lockToken, bytes, anonymous, gift.message) }
        if (outcome !is RpcOutcome.Ok) {
            // The stored gift keeps its old items, locked until the lock runs out; the player gets back what was
            // in the editor. Logged so staff can check this gift by hand.
            log.atSevere().log("Could not save gift %s of %s, items returned", gift.id, player.name)
            player.sendTranslated("imp.common.unavailable")
            return ItemReturn.giveLater(player, everything, fallback)
        }
        when (outcome.value) {
            is SaveGiftResult.Saved -> {
                player.sendTranslated("imp.gift.saved", "recipient" to gift.recipientName)
                ItemReturn.giveLater(player, overflow, fallback)
            }
            SaveGiftResult.Empty -> return withdraw(player, gift, lockToken, everything, fallback, "imp.gift.withdrawn-empty")
            SaveGiftResult.TooLarge -> {
                player.sendTranslated("imp.gift.too-large")
                return withdraw(player, gift, lockToken, everything, fallback)
            }
            SaveGiftResult.LockLost -> {
                player.sendTranslated("imp.gift.lock-lost")
                ItemReturn.giveLater(player, everything, fallback)
            }
        }
    }

    /** Withdraws [gift], locked with [lockToken]; the editor contents [items] go back in any case. */
    suspend fun withdraw(
        player: Player,
        gift: Gift,
        lockToken: UUID,
        items: List<ItemStack>,
        fallback: Location,
        messageKey: String = "imp.gift.withdrawn",
    ) {
        when (val outcome = rpcCall { giftRpc.withdraw(gift.id, lockToken) }) {
            is RpcOutcome.Ok -> when (outcome.value) {
                is WithdrawGiftResult.Withdrawn -> player.sendTranslated(messageKey, "recipient" to gift.recipientName)
                WithdrawGiftResult.LockLost -> player.sendTranslated("imp.gift.lock-lost")
            }
            is RpcOutcome.Unavailable -> {
                log.atSevere().log("Could not withdraw gift %s of %s, items returned", gift.id, player.name)
                player.sendTranslated("imp.common.unavailable")
            }
        }
        ItemReturn.giveLater(player, items, fallback)
    }

    /** Replaces the message of the open gift [giftId] of [player], locking it only for this change. */
    suspend fun saveMessage(player: Player, giftId: ULong, message: String) {
        val begin = rpcCall { giftRpc.beginEdit(giftId, player.uniqueId) }
        if (begin !is RpcOutcome.Ok) return player.sendTranslated("imp.common.unavailable")
        val locked = when (val result = begin.value) {
            is BeginEditResult.Success -> result
            BeginEditResult.Busy -> return player.sendTranslated("imp.gift.busy")
            BeginEditResult.AlreadyCollected, BeginEditResult.NotFound -> return player.sendTranslated("imp.gift.gone")
        }
        val gift = locked.gift
        val saved = rpcCall { giftRpc.saveEdit(giftId, locked.lockToken, gift.items, gift.anonymous, message) }
        if (saved is RpcOutcome.Ok && saved.value is SaveGiftResult.Saved) {
            player.sendTranslated("imp.gift.message-saved", "recipient" to gift.recipientName)
        } else {
            player.sendTranslated("imp.common.unavailable")
        }
    }

    /**
     * Hands [player] the package of [gift] if it fits into the inventory. The microservice marks the gift
     * collected before the package is handed out, so there is never a second one.
     */
    suspend fun collect(player: Player, gift: ReceivedGift) {
        if (!player.isOnline) return
        // Built first: without the Nexo item the gift must stay uncollected.
        val (item, fits) = withContext(plugin.entityDispatcher(player)) {
            val item = GiftPackage.create(player.language(), gift.id, player.uniqueId, player.name, gift.senderName)
            item to (item != null && InventorySpace.fits(player.inventory.storageContents, listOf(item)))
        }
        if (item == null) {
            log.atSevere().log("Nexo item '%s' of the config does not exist", ImpConfig.getConfig().packageItemId)
            return player.sendTranslated("imp.common.error")
        }
        if (!fits) return player.sendTranslated("imp.collect.no-space")

        val outcome = rpcCall { giftRpc.collect(gift.id, player.uniqueId) }
        if (outcome !is RpcOutcome.Ok) return player.sendTranslated("imp.common.unavailable")
        when (val result = outcome.value) {
            is CollectGiftResult.Success -> {
                ItemReturn.giveLater(player, listOf(item), player.location)
                player.sendTranslated("imp.collect.success")
                GiftNotifier.collected(result.sender, result.recipientName)
            }
            CollectGiftResult.NotOpen -> player.sendTranslated("imp.collect.not-open")
            CollectGiftResult.NotFound -> player.sendTranslated("imp.gift.gone")
            CollectGiftResult.Busy -> player.sendTranslated("imp.collect.busy")
        }
    }
}
