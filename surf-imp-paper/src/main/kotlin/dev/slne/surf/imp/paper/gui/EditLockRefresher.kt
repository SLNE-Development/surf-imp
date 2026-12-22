package dev.slne.surf.imp.paper.gui

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.scope
import dev.slne.surf.api.core.util.runWithFixedDelay
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.plugin
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bukkit.Bukkit

/**
 * Keeps the microservice locks of open gift editors alive, so a gift cannot be collected while its sender
 * still edits it. If a lock was lost, the editor is closed; closing tries to save and otherwise gives the
 * items back.
 */
class EditLockRefresher {

    private var job: Job? = null

    fun start() {
        job = plugin.scope.runWithFixedDelay(INTERVAL, taskName = "imp-edit-lock-refresher") { tick() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    // Each lease is refreshed on its own, so a slow call cannot use up the time of the others.
    private suspend fun tick() = coroutineScope {
        for ((playerId, mode) in GiftEditor.openEdits()) {
            launch { withTimeoutOrNull(DEADLINE) { refresh(playerId, mode) } }
        }
    }

    private suspend fun refresh(playerId: UUID, mode: GiftEditor.Mode.Edit) {
        // Unreachable microservice: keep editing, the next tick tries again before the lock runs out.
        val outcome = rpcCall { giftRpc.refreshEdit(mode.gift.id, mode.lockToken) } as? RpcOutcome.Ok ?: return
        if (outcome.value) return
        val player = Bukkit.getPlayer(playerId) ?: return
        withContext(plugin.entityDispatcher(player)) {
            val holder = player.openInventory.topInventory.holder as? GiftEditor.Holder
            if (holder?.mode === mode) {
                player.sendTranslated("imp.gift.lock-lost")
                player.closeInventory()
            }
        }
    }

    private companion object {
        /** A fifth of the lock duration, so a few failed refreshes in a row still keep the lock. */
        val INTERVAL = GiftLimits.EDIT_LOCK_DURATION / 5
        val DEADLINE = INTERVAL / 2
    }
}
