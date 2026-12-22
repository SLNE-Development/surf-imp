package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.journal.Operations
import dev.slne.surf.imp.paper.journal.PendingOp
import dev.slne.surf.imp.paper.plugin
import dev.slne.surf.imp.paper.util.runOnThread
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import org.bukkit.entity.Player
import java.util.UUID

/** Changing a gift's message, taking gifts back and collecting them. */
object GiftService {

    private val log = logger()

    /** Replaces the message of the open gift [giftId] of [player], locking it only for this change. */
    suspend fun saveMessage(player: Player, giftId: ULong, message: String) {
        val locked = EditLocks.acquireForChange(player, giftId) ?: return
        val gift = locked.gift
        val saved = rpcCall {
            giftRpc.saveEdit(
                UUID.randomUUID(), giftId, locked.lockToken, locked.items, gift.itemCount, gift.anonymous, message,
            )
        }
        val key = when (saved) {
            is RpcOutcome.Unavailable -> "imp.common.unavailable"
            is RpcOutcome.Ok -> when (saved.value) {
                SaveGiftResult.Saved -> "imp.gift.message-saved"
                SaveGiftResult.Ended -> "imp.gift.edit-ended"
                SaveGiftResult.LockLost -> "imp.gift.message-lock-lost"
                // The contents are sent back as they were stored.
                SaveGiftResult.Empty, SaveGiftResult.TooLarge -> "imp.common.error"
            }
        }
        player.sendTranslated(key, "recipient" to gift.recipientName)
    }

    /**
     * Takes the open gift [giftId] of [player] back without opening the editor: it is deleted and its items
     * return to the player. Returns after the first attempt, like [collect].
     */
    suspend fun takeBack(player: Player, giftId: ULong) {
        val locked = EditLocks.acquire(player, giftId) ?: return
        val gift = locked.gift
        var attempt: Job? = null
        try {
            player.runOnThread {
                if (!player.isConnected) return@runOnThread
                attempt = Operations.submit(
                    player,
                    PendingOp.Withdraw(
                        giftId, locked.lockToken, gift.recipientName, locked.items, ByteArray(0), "imp.gift.withdrawn",
                    ),
                )
            }
        } finally {
            if (attempt == null) EditLocks.release(locked)
        }
        attempt?.join()
    }

    /**
     * Collects [gift]; its package is handed to [player] once the microservice marked the gift collected.
     * Returns after the first attempt, so a list loaded afterwards is up to date unless the gift is still
     * [pending][Operations.isPending].
     */
    suspend fun collect(player: Player, gift: ReceivedGift) {
        if (!player.isOnline) return
        withContext(plugin.entityDispatcher(player)) { submitCollect(player, gift) }?.join()
    }

    /** Checks that [player] can take the package and submits collecting [gift]; null if it was not submitted. */
    private fun submitCollect(player: Player, gift: ReceivedGift): Job? {
        if (Operations.isPending(gift.id)) {
            player.sendTranslated("imp.gift.pending")
            return null
        }
        // Built first: without the Nexo item the gift must stay uncollected.
        val item = GiftPackage.create(player.language(), gift.id, player.uniqueId, player.name, gift.senderName)
        if (item == null) {
            log.atSevere().log("Nexo item '%s' of the config does not exist", ImpConfig.getConfig().packageItemId)
            player.sendTranslated("imp.common.error")
            return null
        }
        if (!InventorySpace.fits(player.inventory.storageContents, listOf(item))) {
            player.sendTranslated("imp.collect.no-space")
            return null
        }
        return Operations.submit(player, PendingOp.Collect(gift.id, player.name, player.language()))
    }
}
