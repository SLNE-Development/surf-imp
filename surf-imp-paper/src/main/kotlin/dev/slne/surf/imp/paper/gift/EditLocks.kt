package dev.slne.surf.imp.paper.gift

import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.journal.Operations
import org.bukkit.entity.Player
import java.util.UUID

/** Takes and releases the microservice's edit lock of a gift, and tells the sender why it could not be taken. */
object EditLocks {

    /** Locks the open gift [giftId] of [player]; null if that failed, the player was told why then. */
    suspend fun acquire(player: Player, giftId: ULong): BeginEditResult.Success? {
        val problem = if (Operations.isPending(giftId)) {
            "imp.gift.pending"
        } else {
            when (val begin = rpcCall { giftRpc.beginEdit(giftId, player.uniqueId) }) {
                is RpcOutcome.Unavailable -> "imp.common.unavailable"
                is RpcOutcome.Ok -> when (val result = begin.value) {
                    is BeginEditResult.Success -> return result
                    BeginEditResult.Busy -> "imp.gift.busy"
                    BeginEditResult.AlreadyCollected, BeginEditResult.NotFound -> "imp.gift.gone"
                }
            }
        }
        player.sendTranslated(problem)
        return null
    }

    /** Like [acquire], for changing the gift: refused from the end date on. */
    suspend fun acquireForChange(player: Player, giftId: ULong): BeginEditResult.Success? {
        val schedule = rpcCall { scheduleRpc.getSchedule() }
        if (schedule !is RpcOutcome.Ok) {
            player.sendTranslated("imp.common.unavailable")
            return null
        }
        if (schedule.value.ended) {
            player.sendTranslated("imp.gift.edit-ended")
            return null
        }
        return acquire(player, giftId)
    }

    /** Releases a lock without changing the gift, by saving its contents as they were. */
    suspend fun release(locked: BeginEditResult.Success) {
        val gift = locked.gift
        rpcCall {
            giftRpc.saveEdit(
                UUID.randomUUID(), gift.id, locked.lockToken, locked.items, gift.itemCount, gift.anonymous, gift.message,
            )
        }
    }
}
