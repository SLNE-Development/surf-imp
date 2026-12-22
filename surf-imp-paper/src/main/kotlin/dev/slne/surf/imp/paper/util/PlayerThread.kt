package dev.slne.surf.imp.paper.util

import dev.slne.surf.imp.paper.plugin
import io.papermc.paper.threadedregions.scheduler.EntityScheduler
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Runs [block] on the player's thread and returns its result, or null if the player left before it ran. Unlike
 * `withContext(plugin.entityDispatcher(player))` it always returns then, so a `finally` around it is reached.
 */
suspend fun <T> Player.runOnThread(block: () -> T): T? = scheduler.runOrNull(plugin, block)

internal suspend fun <T> EntityScheduler.runOrNull(plugin: Plugin, block: () -> T): T? =
    suspendCoroutine { continuation ->
        val scheduled = execute(
            plugin,
            { continuation.resumeWith(runCatching(block)) },
            { continuation.resume(null) },
            1L,
        )
        // Neither callback is called for a player who is gone already.
        if (!scheduled) continuation.resume(null)
    }
