package dev.slne.surf.imp.paper.gui

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.gift.GiftItems
import dev.slne.surf.imp.paper.gift.GiftService
import dev.slne.surf.imp.paper.gift.ItemReturn
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.i18n.translate
import dev.slne.surf.imp.paper.plugin
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import java.util.UUID

/**
 * Editor of one gift: the items go into the framed part of rows 1 to 5, row 6 holds the buttons (see [EditorLayout]). A plain Bukkit inventory, because the
 * surf inventory framework does not support slots the player fills freely. Clicks are guarded by
 * `GiftEditorListener`, which also calls [handleClose].
 *
 * A new gift is only stored when "send" is clicked twice; closing it otherwise gives the items back. An
 * existing gift is locked in the microservice while its editor is open ([EditLockRefresher] keeps the lock
 * alive) and saved whenever the editor closes.
 */
object GiftEditor {

    const val BACK_SLOT = 45
    const val WITHDRAW_SLOT = 47
    const val ANONYMOUS_SLOT = 49
    const val RECIPIENT_SLOT = 52
    const val SEND_SLOT = 53

    private val log = logger()

    /** What the editor is for: a gift that does not exist yet, or a stored open gift locked with [Edit.lockToken]. */
    sealed interface Mode {
        val recipient: UUID
        val recipientName: String

        class New(
            override val recipient: UUID,
            override val recipientName: String,
            val message: String,
        ) : Mode

        class Edit(val gift: Gift, val lockToken: UUID) : Mode {
            override val recipient get() = gift.recipient
            override val recipientName get() = gift.recipientName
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

        /** Stored items that do not fit into the editor; they go back to the sender when it closes. */
        var overflow: List<ItemStack> = emptyList()

        val view: Inventory = Bukkit.createInventory(
            this,
            EditorLayout.SIZE,
            SurfMenuTitle.of(
                translate(language, "imp.gui.editor.title", "recipient" to mode.recipientName),
                EditorLayout.lockedSlots,
            ),
        )

        override fun getInventory() = view

        fun contents(): List<ItemStack> = EditorLayout.contentSlots.mapNotNull { view.getItem(it)?.takeUnless(ItemStack::isEmpty) }

        fun renderButtons() {
            // Unused slots stay empty, so they show as the blocked fields of the frame.
            view.setItem(BACK_SLOT, if (mode is Mode.New) cancelIcon(language) else backIcon(language))
            view.setItem(RECIPIENT_SLOT, recipientIcon(language, mode.recipient, mode.recipientName))
            view.setItem(ANONYMOUS_SLOT, anonymousIcon(language, anonymous))
            view.setItem(SEND_SLOT, if (mode is Mode.New) sendIcon(language, confirmSend) else saveIcon(language))
            if (mode is Mode.Edit) view.setItem(WITHDRAW_SLOT, withdrawIcon(language, confirmWithdraw))
        }
    }

    /** Opens an empty editor for a new gift; must run on the player's thread. */
    fun openNew(player: Player, recipient: UUID, recipientName: String, anonymous: Boolean, message: String) {
        val holder = Holder(Mode.New(recipient, recipientName, message), anonymous, player.language())
        holder.renderButtons()
        player.openInventory(holder.view)
    }

    /**
     * Locks gift [giftId] in the microservice and opens it in the editor; can be called from any thread. Only
     * the sender may edit, and only while the gift is open.
     */
    fun openEdit(player: Player, giftId: ULong) {
        plugin.launch {
            val outcome = rpcCall { giftRpc.beginEdit(giftId, player.uniqueId) }
            if (outcome !is RpcOutcome.Ok) return@launch player.sendTranslated("imp.common.unavailable")
            val result = when (val value = outcome.value) {
                is BeginEditResult.Success -> value
                BeginEditResult.Busy -> return@launch player.sendTranslated("imp.gift.busy")
                BeginEditResult.AlreadyCollected -> return@launch player.sendTranslated("imp.gift.gone")
                BeginEditResult.NotFound -> return@launch player.sendTranslated("imp.gift.gone")
            }

            var opened = false
            if (player.isOnline) {
                withContext(plugin.entityDispatcher(player)) {
                    val gift = result.gift
                    val holder = Holder(Mode.Edit(gift, result.lockToken), gift.anonymous, player.language())
                    val (shown, overflow) = EditorLayout.split(GiftItems.decode(gift.items))
                    shown.zip(EditorLayout.contentSlots).forEach { (item, slot) -> holder.view.setItem(slot, item) }
                    holder.overflow = overflow
                    holder.renderButtons()
                    player.openInventory(holder.view)
                    if (overflow.isNotEmpty()) player.sendTranslated("imp.gift.overflow", "count" to overflow.size)
                    opened = true
                }
            }
            // Not opened: release the lock by saving the unchanged contents.
            if (!opened) {
                val gift = result.gift
                rpcCall { giftRpc.saveEdit(giftId, result.lockToken, gift.items, gift.anonymous, gift.message) }
            }
        }
    }

    /** Called on the player's thread when an editor closed: sends, saves, withdraws or gives the items back. */
    fun handleClose(player: Player, holder: Holder) {
        if (holder.handled) return
        holder.handled = true
        val items = holder.contents()
        // Taken now: when the editor closes because the player quits, they are gone afterwards.
        val location = player.location

        when (val mode = holder.mode) {
            is Mode.New -> {
                if (holder.closeAction == CloseAction.SEND) {
                    plugin.launch {
                        GiftService.send(
                            player, mode.recipient, mode.recipientName, items, holder.anonymous, mode.message, location,
                        )
                    }
                } else {
                    ItemReturn.give(player, items)
                    if (holder.closeAction == CloseAction.BACK) GiftMenus.openMain(player)
                }
            }

            is Mode.Edit -> plugin.launch {
                if (holder.closeAction == CloseAction.WITHDRAW) {
                    GiftService.withdraw(player, mode.gift, mode.lockToken, items + holder.overflow, location)
                } else {
                    GiftService.saveEdit(player, mode.gift, mode.lockToken, items, holder.overflow, holder.anonymous, location)
                }
                if (holder.closeAction == CloseAction.BACK && player.isOnline) GiftMenus.openSent(player)
            }
        }
    }

    /** The editors of existing gifts that are open on this server, for [EditLockRefresher]. */
    fun openEdits(): List<Pair<Player, Mode.Edit>> = Bukkit.getOnlinePlayers().mapNotNull { player ->
        val holder = player.openInventory.topInventory.holder as? Holder ?: return@mapNotNull null
        val mode = holder.mode as? Mode.Edit ?: return@mapNotNull null
        if (holder.handled) null else player to mode
    }

    /**
     * Handles every open editor before the plugin stops, because coroutines launched from the close listener
     * would no longer finish: new gifts give their items back, edited gifts are saved right here.
     */
    suspend fun shutdown() {
        for (player in Bukkit.getOnlinePlayers()) {
            val holder = player.openInventory.topInventory.holder as? Holder ?: continue
            if (holder.handled) continue
            holder.handled = true
            val items = holder.contents()
            holder.view.clear()
            player.closeInventory()

            when (val mode = holder.mode) {
                is Mode.New -> ItemReturn.give(player, items)
                is Mode.Edit -> saveOnShutdown(player, mode, items, holder.overflow, holder.anonymous)
            }
        }
    }

    /** Saves an edited gift; whatever cannot be saved goes back to the player. */
    private suspend fun saveOnShutdown(
        player: Player,
        mode: Mode.Edit,
        items: List<ItemStack>,
        overflow: List<ItemStack>,
        anonymous: Boolean,
    ) {
        val bytes = GiftItems.encode(items)
        val saved = if (items.isEmpty() || bytes.size > GiftLimits.MAX_ITEM_BYTES) {
            // Empty or too large: withdraw and keep the items with the player.
            rpcCall { giftRpc.withdraw(mode.gift.id, mode.lockToken) }
            false
        } else {
            val outcome = rpcCall { giftRpc.saveEdit(mode.gift.id, mode.lockToken, bytes, anonymous, mode.gift.message) }
            outcome is RpcOutcome.Ok && outcome.value is SaveGiftResult.Saved
        }
        if (!saved) {
            if (items.isNotEmpty()) log.atWarning().log("Gift %s of %s not saved on shutdown, items returned", mode.gift.id, player.name)
            ItemReturn.give(player, items)
        }
        // Either way the stored gift no longer holds them.
        ItemReturn.give(player, overflow)
    }
}
