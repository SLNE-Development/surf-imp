package dev.slne.surf.imp.paper.listener

import dev.slne.surf.imp.paper.gift.GiftPackage
import dev.slne.surf.imp.paper.gift.PackageService
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.event.player.PlayerInteractEvent

/** Unwraps a gift package on right click and keeps it from being used as its base material. */
object GiftPackageListener : Listener {

    // Before other plugins, so Nexo does not place or use the item.
    @EventHandler(priority = EventPriority.LOWEST)
    fun onInteract(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_AIR && event.action != Action.RIGHT_CLICK_BLOCK) return
        val binding = GiftPackage.read(event.item) ?: return
        // Never used as its base material, even where the click still reaches the block.
        event.setUseItemInHand(Event.Result.DENY)
        // Chests, doors and the like still open, unless the player sneaks.
        @Suppress("DEPRECATION")
        if (event.clickedBlock?.type?.isInteractable == true && !event.player.isSneaking) return
        event.isCancelled = true
        PackageService.unwrap(event.player, binding)
    }

    @EventHandler
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        if (event.inventory.matrix.any { GiftPackage.read(it) != null }) event.inventory.result = null
    }
}
