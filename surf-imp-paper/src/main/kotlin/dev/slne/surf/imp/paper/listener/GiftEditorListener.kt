package dev.slne.surf.imp.paper.listener

import dev.slne.surf.imp.paper.gui.GiftEditor
import dev.slne.surf.imp.paper.gui.GiftEditor.CloseAction
import dev.slne.surf.imp.paper.i18n.sendTranslated
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

/** Locks row 6 of the gift editor, handles its buttons and hands a closed editor to [GiftEditor.handleClose]. */
object GiftEditorListener : Listener {

    private val buttonSlots = GiftEditor.CONTENT_SLOTS until 54

    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val holder = event.view.topInventory.holder as? GiftEditor.Holder ?: return
        val player = event.whoClicked as? Player ?: return

        if (event.rawSlot !in buttonSlots) {
            // A shift click from the player's inventory would fill the empty fields of the button row
            // once the content rows are full, so the item is moved into the content rows by hand.
            if (event.action == InventoryAction.MOVE_TO_OTHER_INVENTORY && event.clickedInventory != event.view.topInventory) {
                event.isCancelled = true
                event.currentItem = moveIntoContent(event.view.topInventory, event.currentItem ?: return)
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
        if (event.view.topInventory.holder !is GiftEditor.Holder) return
        if (event.rawSlots.any { it in buttonSlots }) event.isCancelled = true
    }

    @EventHandler
    fun onClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder as? GiftEditor.Holder ?: return
        val player = event.player as? Player ?: return
        GiftEditor.handleClose(player, holder)
    }

    private fun close(player: Player, holder: GiftEditor.Holder, action: CloseAction) {
        holder.closeAction = action
        player.closeInventory()
    }

    /**
     * Moves [item] into the content rows of [inventory], first onto equal stacks, then into empty slots.
     * Returns what did not fit, or null if all of it did.
     */
    private fun moveIntoContent(inventory: Inventory, item: ItemStack): ItemStack? {
        if (item.isEmpty) return null
        val rest = item.clone()
        val contentSlots = 0 until GiftEditor.CONTENT_SLOTS
        for (slot in contentSlots) {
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

    /** Whether [item] stacks with any button of the editor's last row. */
    private fun Inventory.matchesButton(item: ItemStack): Boolean =
        !item.isEmpty && buttonSlots.any { getItem(it)?.isSimilar(item) == true }
}
