package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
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
        fallback: Location,
    ) {
        val bytes = GiftItems.encode(items)
        if (bytes.size > GiftLimits.MAX_ITEM_BYTES) {
            player.sendTranslated("imp.gift.too-large")
            return ItemReturn.giveLater(player, items, fallback)
        }

        val outcome = rpcCall { giftRpc.create(player.uniqueId, player.name, recipient, recipientName, bytes, anonymous) }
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

        val outcome = rpcCall { giftRpc.saveEdit(gift.id, lockToken, bytes, anonymous) }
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

    /**
     * Collects [gift] for [player] if everything fits into the inventory. The microservice marks it collected
     * before the items are handed out, so it can never be collected twice.
     */
    suspend fun collect(player: Player, gift: ReceivedGift) {
        if (!player.isOnline) return
        val fits = withContext(plugin.entityDispatcher(player)) {
            InventorySpace.fits(player.inventory.storageContents, GiftItems.decode(gift.items))
        }
        if (!fits) return player.sendTranslated("imp.collect.no-space")

        val outcome = rpcCall { giftRpc.collect(gift.id, player.uniqueId) }
        if (outcome !is RpcOutcome.Ok) return player.sendTranslated("imp.common.unavailable")
        when (val result = outcome.value) {
            is CollectGiftResult.Success -> {
                // The stored items count, even if the sender changed them since the list was loaded.
                ItemReturn.giveLater(player, GiftItems.decode(result.items), player.location)
                val sender = result.senderName
                if (sender == null) {
                    player.sendTranslated("imp.collect.success-anonymous")
                } else {
                    player.sendTranslated("imp.collect.success", "sender" to sender)
                }
                GiftNotifier.collected(result.sender, result.recipientName)
            }
            CollectGiftResult.NotOpen -> player.sendTranslated("imp.collect.not-open")
            CollectGiftResult.NotFound -> player.sendTranslated("imp.gift.gone")
            CollectGiftResult.Busy -> player.sendTranslated("imp.collect.busy")
        }
    }
}
