package dev.slne.surf.imp.paper.gui

import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.paper.gift.EditLocks
import dev.slne.surf.imp.paper.gift.GiftItems
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.i18n.translate
import dev.slne.surf.imp.paper.journal.Operations
import dev.slne.surf.imp.paper.journal.PendingOp
import dev.slne.surf.imp.paper.plugin
import dev.slne.surf.imp.paper.random.Reservations
import dev.slne.surf.imp.paper.util.runOnThread
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

/**
 * Editor of one gift: the items go into the framed part of rows 1 to 5, row 6 holds the buttons (see [EditorLayout]). A plain Bukkit inventory, because the
 * surf inventory framework does not support slots the player fills freely. Clicks are guarded by
 * `GiftEditorListener`, which also calls [handleClose].
 *
 * A new gift is only stored when "send" is clicked twice; closing it otherwise gives the items back. An
 * existing gift is locked in the microservice while its editor is open ([EditLockRefresher] keeps the lock
 * alive) and saved whenever the editor closes.
 *
 * The stored stacks of an existing gift belong to the microservice until it confirmed their removal: they
 * cannot be moved, only marked. Items put in by the player stay theirs until the gift is saved.
 */
object GiftEditor {

    const val BACK_SLOT = 45
    const val WITHDRAW_SLOT = 47
    const val ANONYMOUS_SLOT = 49
    const val RECIPIENT_SLOT = 52
    const val SEND_SLOT = 53

    /** What the editor is for: a gift that does not exist yet, or a stored open gift locked with [Edit.lockToken]. */
    sealed interface Mode {
        val recipient: UUID
        val recipientName: String

        /** The recipient's name as the sender may see it; null while it is still secret. */
        val shownName: String?

        /** @property reservation held while the editor is open if the recipient was drawn at random, otherwise null */
        class New(
            override val recipient: UUID,
            override val recipientName: String,
            override val shownName: String?,
            val message: String,
            val reservation: Reservations.Reservation?,
        ) : Mode

        /** @property locked the gift as it is stored, with its lock */
        class Edit(val locked: BeginEditResult.Success) : Mode {
            val gift get() = locked.gift
            val lockToken get() = locked.lockToken
            override val recipient get() = gift.recipient
            override val recipientName get() = gift.recipientName
            override val shownName get() = gift.recipientName
        }
    }

    /** What happens when the editor closes, set by the button that closed it. */
    enum class CloseAction { NONE, SEND, WITHDRAW, BACK }

    class Holder(val mode: Mode, var anonymous: Boolean, val language: String) : InventoryHolder {
        var closeAction = CloseAction.NONE

        /** Set after the first click on "send" / "withdraw"; the second click carries it out. */
        var confirmSend = false
        var confirmWithdraw = false

        /** Set once the editor was handled (closed or saved on shutdown), so it is never handled twice. */
        var handled = false

        /** Set once a button closes the editor in the next tick; it takes no more clicks. */
        var closing = false

        /** The stored stacks of an edited gift by their slot, as they are stored. */
        private val stored = mutableMapOf<Int, ItemStack>()

        /** Slots of stored stacks the sender takes out with the next save. */
        private val removals = mutableSetOf<Int>()

        /** Stored stacks that do not fit into the editor; they go back to the sender with the next save. */
        private var overflow: List<ItemStack> = emptyList()

        val view: Inventory = Bukkit.createInventory(
            this,
            EditorLayout.SIZE,
            SurfMenuTitle.of(
                mode.shownName?.let { translate(language, "imp.gui.editor.title", "recipient" to it) }
                    ?: translate(language, "imp.gui.editor.title-random"),
                EditorLayout.lockedSlots,
            ),
        )

        override fun getInventory() = view

        /** Fills the editor with the stored stacks of the gift. */
        fun showStored(items: List<ItemStack>) {
            val (shown, rest) = EditorLayout.split(items)
            shown.zip(EditorLayout.contentSlots).forEach { (item, slot) ->
                stored[slot] = item
                view.setItem(slot, item.clone())
            }
            overflow = rest
        }

        fun isStored(slot: Int) = slot in stored

        fun matchesStored(item: ItemStack) = !item.isEmpty && stored.keys.any { view.getItem(it)?.isSimilar(item) == true }

        /** Marks the stored stack in [slot] for removal, or takes the mark away. */
        fun toggleRemoval(slot: Int) {
            val item = stored[slot] ?: return
            if (removals.remove(slot)) {
                view.setItem(slot, item.clone())
            } else {
                removals += slot
                view.setItem(slot, markedForRemoval(language, item))
            }
        }

        /** The stacks the player put in from the inventory. */
        fun added(): List<ItemStack> = EditorLayout.contentSlots.filterNot(::isStored)
            .mapNotNull { view.getItem(it)?.takeUnless(ItemStack::isEmpty) }

        /** Every stored stack of the gift. */
        fun allStored(): List<ItemStack> = stored.values.toList() + overflow

        fun removed(): List<ItemStack> = stored.filterKeys { it in removals }.values.toList() + overflow

        /** What the gift holds after saving. */
        fun contents(): List<ItemStack> = stored.filterKeys { it !in removals }.values.toList() + added()

        fun renderButtons() {
            // Unused slots stay empty, so they show as the blocked fields of the frame.
            view.setItem(BACK_SLOT, if (mode is Mode.New) cancelIcon(language) else backIcon(language))
            view.setItem(
                RECIPIENT_SLOT,
                recipientIcon(language, mode.recipient, mode.shownName, mode is Mode.Edit),
            )
            view.setItem(ANONYMOUS_SLOT, anonymousIcon(language, anonymous))
            view.setItem(SEND_SLOT, if (mode is Mode.New) sendIcon(language, confirmSend) else saveIcon(language))
            if (mode is Mode.Edit) view.setItem(WITHDRAW_SLOT, withdrawIcon(language, confirmWithdraw))
        }
    }

    /** The open editors by player. */
    private val sessions = ConcurrentHashMap<UUID, Holder>()

    @Volatile
    private var stopping = false

    /**
     * Opens an empty editor for a new gift; must run on the player's thread. Once it opened, the editor
     * releases [reservation] when it closes.
     *
     * @param shownName the recipient's name for the sender, or null if they learn it only after sending
     * @return false if the editor did not open
     */
    fun openNew(
        player: Player,
        recipient: UUID,
        recipientName: String,
        shownName: String?,
        anonymous: Boolean,
        message: String,
        reservation: Reservations.Reservation? = null,
    ): Boolean {
        val holder = Holder(Mode.New(recipient, recipientName, shownName, message, reservation), anonymous, player.language())
        holder.renderButtons()
        return show(player, holder)
    }

    /** False if the editor did not open, e.g. because another plugin cancelled it or the player left. */
    private fun show(player: Player, holder: Holder): Boolean {
        // The entity dispatcher also runs for a player who just left. Their view would "open" but never close,
        // and its lock would be refreshed forever. Not isOnline: it is still true then, and again after a rejoin.
        if (stopping || !player.isConnected) return false
        player.openInventory(holder.view)
        val shown = player.openInventory.topInventory.holder === holder
        if (shown) sessions[player.uniqueId] = holder
        return shown
    }

    /**
     * Locks gift [giftId] in the microservice and opens it in the editor; can be called from any thread. Only
     * the sender may edit, only while the gift is open and before the end date.
     */
    fun openEdit(player: Player, giftId: ULong) {
        plugin.launch {
            val result = EditLocks.acquireForChange(player, giftId) ?: return@launch
            var opened = false
            try {
                if (player.isOnline) {
                    player.runOnThread {
                        val holder = Holder(Mode.Edit(result), result.gift.anonymous, player.language())
                        holder.showStored(GiftItems.decode(result.items))
                        holder.renderButtons()
                        opened = show(player, holder)
                        val overflow = holder.removed().size
                        if (opened && overflow > 0) player.sendTranslated("imp.gift.overflow", "count" to overflow)
                    }
                }
            } finally {
                if (!opened) EditLocks.release(result)
            }
        }
    }

    /** Called on the player's thread when an editor closed: sends, saves, withdraws or gives the items back. */
    fun handleClose(player: Player, holder: Holder) {
        if (holder.handled) return
        holder.handled = true
        sessions.remove(player.uniqueId, holder)
        try {
            finish(player, holder)
        } finally {
            // Only now: a gift that is being sent is in the journal and counts from there.
            (holder.mode as? Mode.New)?.reservation?.release()
        }
    }

    private fun finish(player: Player, holder: Holder) {
        val mode = holder.mode
        val op = operation(player, holder, holder.closeAction)
        if (op == null) {
            Operations.give(player, holder.added())
            if (mode is Mode.Edit) {
                releaseUnchanged(player, mode, holder.closeAction)
            } else if (holder.closeAction == CloseAction.BACK) {
                GiftMenus.openMain(player)
            }
            return
        }
        val attempt = Operations.submit(player, op) ?: return Operations.give(player, holder.added())
        if (mode is Mode.Edit && holder.closeAction == CloseAction.BACK) {
            plugin.launch {
                // The list would still show the gift as it was before.
                attempt.join()
                if (player.isConnected && !Operations.isPending(mode.gift.id)) GiftMenus.openSent(player)
            }
        }
    }

    /** Leaves the gift as it is stored and frees its lock; if that fails, the lock runs out by itself. */
    private fun releaseUnchanged(player: Player, mode: Mode.Edit, action: CloseAction) {
        if (!plugin.isEnabled) return
        plugin.launch {
            EditLocks.release(mode.locked)
            if (action == CloseAction.BACK && player.isConnected) GiftMenus.openSent(player)
        }
    }

    /** What closing the editor with [action] asks of the microservice; null if it only returns the added items. */
    private fun operation(player: Player, holder: Holder, action: CloseAction): PendingOp? {
        val contents = holder.contents()
        val bytes = GiftItems.encode(contents)
        val tooLarge = bytes.size > GiftLimits.MAX_ITEM_BYTES
        return when (val mode = holder.mode) {
            is Mode.New -> when {
                action != CloseAction.SEND -> null
                tooLarge -> {
                    player.sendTranslated("imp.gift.too-large")
                    null
                }
                else -> PendingOp.Send(
                    player.name, mode.recipient, mode.recipientName, bytes, contents.size, holder.anonymous,
                    mode.message,
                )
            }

            is Mode.Edit -> when {
                // An emptied gift is withdrawn.
                action == CloseAction.WITHDRAW || contents.isEmpty() -> PendingOp.Withdraw(
                    mode.gift.id, mode.lockToken, mode.recipientName, GiftItems.encode(holder.allStored()),
                    GiftItems.encode(holder.added()),
                    if (action == CloseAction.WITHDRAW) "imp.gift.withdrawn" else "imp.gift.withdrawn-empty",
                )
                tooLarge -> {
                    player.sendTranslated("imp.gift.edit-too-large")
                    null
                }
                else -> PendingOp.Save(
                    mode.gift.id, mode.lockToken, mode.recipientName, bytes, contents.size, holder.anonymous,
                    mode.gift.message, GiftItems.encode(holder.added()), GiftItems.encode(holder.removed()),
                )
            }
        }
    }

    /** The editors of existing gifts that are open on this server, for [EditLockRefresher]. */
    fun openEdits(): List<Pair<UUID, Mode.Edit>> =
        sessions.entries.mapNotNull { (player, holder) -> (holder.mode as? Mode.Edit)?.let { player to it } }

    /**
     * Handles every open editor before the plugin stops, because the close listener would no longer get its
     * work done: new gifts give their items back, edited gifts go to the journal. Runs on the thread that
     * disables the plugin, which owns every player by then.
     */
    fun shutdown() {
        stopping = true
        sessions.entries.toList().forEach { (playerId, holder) ->
            val player = Bukkit.getPlayer(playerId) ?: return@forEach
            if (holder.handled) return@forEach
            holder.handled = true

            val op = operation(player, holder, CloseAction.NONE)
            if (op == null || Operations.submit(player, op) == null) Operations.give(player, holder.added())
            holder.view.clear()
            player.closeInventory()
        }
        sessions.clear()
    }
}
