package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.scope
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.api.core.util.runWithFixedDelay
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
import dev.slne.surf.imp.paper.plugin
import kotlinx.coroutines.Job
import kotlin.time.Duration.Companion.seconds

/**
 * Asks the microservice every 15 seconds whether gifts can be collected. When that changes to yes, every online
 * recipient on this server is told about their gifts; players who join later are told on join. An unreachable
 * microservice is logged by `rpcCall` and the next tick tries again.
 */
class CollectTicker {

    private var job: Job? = null
    private var wasOpen: Boolean? = null

    fun start() {
        job = plugin.scope.runWithFixedDelay(15.seconds, taskName = "imp-collect-ticker") { tick() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun tick() {
        val schedule = rpcCall { scheduleRpc.getSchedule() } as? RpcOutcome.Ok ?: return
        val open = schedule.value.open
        val opened = wasOpen == false && open
        wasOpen = open
        if (opened) {
            log.atInfo().log("Collect date reached, notifying online recipients")
            GiftNotifier.notifyAllOnline()
        }
    }

    private companion object {
        val log = logger()
    }
}
