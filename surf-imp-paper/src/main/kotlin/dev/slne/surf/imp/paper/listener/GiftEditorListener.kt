package dev.slne.surf.imp.paper.listener

import dev.slne.surf.imp.paper.gui.EditorLayout
import dev.slne.surf.imp.paper.gui.GiftEditor
import dev.slne.surf.imp.paper.gui.GiftEditor.CloseAction
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.plugin
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

/** Locks the frame and button row of the gift editor, handles its buttons and hands a closed editor to [GiftEditor.handleClose]. */
object GiftEditorListener : Listener {

    private val lockedSlots = EditorLayout.lockedSlots

    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val holder = event.view.topInventory.holder as? GiftEditor.Holder ?: return
        val player = event.whoClicked as? Player ?: return
        if (holder.closing) {
            event.isCancelled = true
            return
        }

        // Stored stacks never leave the editor by hand; a click only marks them for removal.
        if (holder.isStored(event.rawSlot)) {
            event.isCancelled = true
            holder.toggleRemoval(event.rawSlot)
            return
        }
        // A double click would collect them onto the cursor.
        if (event.action == InventoryAction.COLLECT_TO_CURSOR && holder.matchesStored(event.cursor)) {
            event.isCancelled = true
            return
        }

        if (event.rawSlot !in lockedSlots) {
            // A shift click from the player's inventory would fill the empty fields of the frame, so the
            // item is moved into the content slots by hand.
            if (event.action == InventoryAction.MOVE_TO_OTHER_INVENTORY && event.clickedInventory != event.view.topInventory) {
                event.isCancelled = true
                event.currentItem = moveIntoContent(holder, event.currentItem ?: return)
                return
            }
            // Clicks elsewhere could still pull a button out (double click collects equal items to the
            // cursor) or push an item onto a button (shift click merges into equal stacks).
            val moved = when (event.action) {
                InventoryAction.COLLECT_TO_CURSOR -> event.cursor
                InventoryAction.MOVE_TO_OTHER_INVENTORY -> event.currentItem
                else -> null
            }
            if (moved != null && event.view.topInventory.matchesButton(moved)) event.isCancelled = true
            return
        }
        event.isCancelled = true

        val isNew = holder.mode is GiftEditor.Mode.New
        when (event.rawSlot) {
            GiftEditor.BACK_SLOT -> close(player, holder, CloseAction.BACK)

            GiftEditor.ANONYMOUS_SLOT -> {
                holder.anonymous = !holder.anonymous
                holder.renderButtons()
            }

            GiftEditor.SEND_SLOT -> when {
                !isNew -> close(player, holder, CloseAction.NONE)
                holder.contents().isEmpty() -> player.sendTranslated("imp.gift.empty")
                holder.confirmSend -> close(player, holder, CloseAction.SEND)
                else -> {
                    holder.confirmSend = true
                    holder.renderButtons()
                }
            }

            GiftEditor.WITHDRAW_SLOT -> if (!isNew) {
                if (holder.confirmWithdraw) {
                    close(player, holder, CloseAction.WITHDRAW)
                } else {
                    holder.confirmWithdraw = true
                    holder.renderButtons()
                }
            }
        }
    }

    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        val holder = event.view.topInventory.holder as? GiftEditor.Holder ?: return
        if (holder.closing || event.rawSlots.any { it in lockedSlots || holder.isStored(it) }) event.isCancelled = true
    }

    @EventHandler
    fun onClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder as? GiftEditor.Holder ?: return
        val player = event.player as? Player ?: return
        GiftEditor.handleClose(player, holder)
    }

    private fun close(player: Player, holder: GiftEditor.Holder, action: CloseAction) {
        holder.closeAction = action
        holder.closing = true
        // Not inside the click event, which still changes the inventory.
        player.scheduler.run(plugin, {
            if (player.openInventory.topInventory.holder === holder) player.closeInventory()
        }, null)
    }

    /**
     * Moves [item] into the content slots of [holder], first onto equal stacks, then into empty slots.
     * Returns what did not fit, or null if all of it did.
     */
    private fun moveIntoContent(holder: GiftEditor.Holder, item: ItemStack): ItemStack? {
        val inventory = holder.view
        if (item.isEmpty) return null
        val rest = item.clone()
        val contentSlots = EditorLayout.contentSlots
        for (slot in contentSlots) {
            if (holder.isStored(slot)) continue
            val target = inventory.getItem(slot) ?: continue
            if (target.isEmpty || !target.isSimilar(rest)) continue
            val moved = minOf(rest.amount, target.maxStackSize - target.amount)
            if (moved <= 0) continue
            inventory.setItem(slot, target.clone().apply { amount += moved })
            rest.amount -= moved
            if (rest.amount == 0) return null
        }
        for (slot in contentSlots) {
            if (inventory.getItem(slot)?.isEmpty == false) continue
            inventory.setItem(slot, rest)
            return null
        }
        return rest
    }

    /** Whether [item] stacks with any button of the editor. */
    private fun Inventory.matchesButton(item: ItemStack): Boolean =
        !item.isEmpty && lockedSlots.any { getItem(it)?.isSimilar(item) == true }
}
