package dev.slne.surf.imp.paper.listener

import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.imp.paper.gift.GiftNotifier
import dev.slne.surf.imp.paper.plugin
import kotlinx.coroutines.delay
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import kotlin.time.Duration.Companion.seconds

/** Tells a joining player about the gifts they can collect. */
object PlayerJoinListener : Listener {

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        // Decided now: a player who is online when collecting opens is told by that announcement.
        if (GiftNotifier.announcementPending) return
        plugin.launch {
            // After the join messages, so it does not get lost among them.
            delay(3.seconds)
            if (player.isOnline) GiftNotifier.notifyCollectable(player)
        }
    }
}
