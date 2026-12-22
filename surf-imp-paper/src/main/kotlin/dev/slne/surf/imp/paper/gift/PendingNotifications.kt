package dev.slne.surf.imp.paper.gift

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Players who still have to be told something. Each is tried until it works once. Thread-safe. */
class PendingNotifications {

    private val waiting = ConcurrentHashMap.newKeySet<UUID>()

    fun add(players: Collection<UUID>) {
        waiting.addAll(players)
    }

    fun clear() = waiting.clear()

    /**
     * Calls [notify] for every waiting player, all at once; those for whom it returns false or fails keep
     * waiting. A player is never notified twice by overlapping calls.
     */
    suspend fun flush(notify: suspend (UUID) -> Boolean) = coroutineScope {
        for (player in waiting.toList()) {
            if (!waiting.remove(player)) continue
            launch {
                var told = false
                try {
                    told = notify(player)
                } finally {
                    if (!told) waiting.add(player)
                }
            }
        }
    }
}
