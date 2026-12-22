package dev.slne.surf.imp.paper.listener

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.imp.paper.gift.GiftNotifier
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.journal.Operations
import dev.slne.surf.imp.paper.plugin
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent

/** Hands a joining player the items waiting for them and tells them about the gifts they can collect. */
object PlayerJoinListener : Listener {

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        // Decided now: a player who is online when collecting opens is told by that announcement.
        val announced = GiftNotifier.announcementPending
        plugin.launch {
            // After the join messages, so it does not get lost among them.
            delay(3.seconds)
            if (!player.isOnline) return@launch
            withContext(plugin.entityDispatcher(player)) {
                if (Operations.handOut(player)) player.sendTranslated("imp.return.delivered")
            }
            if (!announced) GiftNotifier.notifyCollectable(player)
        }
    }
}
