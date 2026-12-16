package dev.slne.surf.imp.paper.listener

import dev.slne.surf.imp.paper.gui.GiftMenus
import dev.slne.surf.imp.paper.npc.ImpNpcs
import dev.slne.surf.imp.paper.util.ClickCooldown
import dev.slne.surf.npc.api.event.NpcInteractEvent
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import kotlin.time.Duration.Companion.seconds

/** Opens the gift menu when a player clicks an NPC linked to the imp. */
object NpcInteractListener : Listener {

    /** A click opens a dialog and queries the database, so one per second is plenty. */
    private val cooldown = ClickCooldown(1.seconds)

    @EventHandler
    fun onInteract(event: NpcInteractEvent) {
        if (!ImpNpcs.isImp(event.npc)) return
        if (!cooldown.tryAcquire(event.player.uniqueId)) return
        GiftMenus.openMain(event.player)
    }
}
