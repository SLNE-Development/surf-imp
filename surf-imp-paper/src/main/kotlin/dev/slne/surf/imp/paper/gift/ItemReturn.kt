package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.regionDispatcher
import dev.slne.surf.imp.paper.plugin
import kotlinx.coroutines.withContext
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/** Hands items to a player without losing any: what does not fit is dropped at their feet. */
object ItemReturn {

    /** Adds [items] to the inventory of [player]; must run on the player's thread. */
    fun give(player: Player, items: List<ItemStack>) {
        if (items.isEmpty()) return
        player.inventory.addItem(*items.toTypedArray()).values.forEach { player.world.dropItem(player.location, it) }
    }

    /**
     * Like [give], callable from any thread. For a player who left meanwhile the items are dropped at
     * [fallback] (where they closed the editor) and never despawn.
     */
    suspend fun giveLater(player: Player, items: List<ItemStack>, fallback: Location) {
        if (items.isEmpty()) return
        if (player.isOnline) {
            withContext(plugin.entityDispatcher(player)) { give(player, items) }
        } else {
            withContext(plugin.regionDispatcher(fallback)) {
                items.forEach { fallback.world.dropItem(fallback, it) { drop -> drop.isUnlimitedLifetime = true } }
            }
        }
    }
}
