package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.BeginEditResult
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import org.bukkit.entity.Player
import java.util.UUID

/** Changing a gift's message and collecting gifts. */
object GiftService {

    private val log = logger()

    /** Replaces the message of the open gift [giftId] of [player], locking it only for this change. */
    suspend fun saveMessage(player: Player, giftId: ULong, message: String) {
        if (Operations.isPending(giftId)) return player.sendTranslated("imp.gift.pending")
        val begin = rpcCall { giftRpc.beginEdit(giftId, player.uniqueId) }
        if (begin !is RpcOutcome.Ok) return player.sendTranslated("imp.common.unavailable")
        val locked = when (val result = begin.value) {
            is BeginEditResult.Success -> result
            BeginEditResult.Busy -> return player.sendTranslated("imp.gift.busy")
            BeginEditResult.AlreadyCollected, BeginEditResult.NotFound -> return player.sendTranslated("imp.gift.gone")
        }
        val gift = locked.gift
        val saved = rpcCall {
            giftRpc.saveEdit(
                UUID.randomUUID(), giftId, locked.lockToken, locked.items, gift.itemCount, gift.anonymous, message,
            )
        }
        if (saved is RpcOutcome.Ok && saved.value == SaveGiftResult.Saved) {
            player.sendTranslated("imp.gift.message-saved", "recipient" to gift.recipientName)
        } else {
            player.sendTranslated("imp.common.unavailable")
        }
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
