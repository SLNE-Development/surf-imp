@file:Suppress("UnstableApiUsage")

package dev.slne.surf.imp.paper.gui

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.api.paper.dialog.base
import dev.slne.surf.api.paper.dialog.dialog
import dev.slne.surf.api.paper.dialog.type
import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.gift.GiftOverview
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.gift.GiftItems
import dev.slne.surf.imp.paper.gift.GiftService
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.i18n.translate
import dev.slne.surf.imp.paper.plugin
import dev.slne.surf.imp.paper.time.DateInput
import io.papermc.paper.dialog.Dialog
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player

/**
 * The dialogs of the imp NPC: the main menu, choosing a recipient, the gifts a player sent and the gifts they
 * can collect. Built per show, because their click callbacks work once. Every `open*` function can be called
 * from any thread.
 */
object GiftMenus {

    private const val NAME_KEY = "name"
    private const val ANONYMOUS_KEY = "anonymous"

    /** Loads the player's overview from the microservice and shows the main menu. */
    fun openMain(player: Player) = loadAndShow(player, { giftRpc.overview(player.uniqueId) }) { language, overview ->
        mainDialog(language, overview)
    }

    /** Shows the gifts the player sent; open ones can be edited from there. */
    fun openSent(player: Player) = loadAndShow(player, { giftRpc.findSent(player.uniqueId) }, ::sentDialog)

    /** Shows the gifts the player can collect, or tells them they cannot collect yet. */
    fun openReceived(player: Player) = loadAndShow(player, { giftRpc.overview(player.uniqueId) }) { language, overview ->
        if (overview.schedule.open) {
            receivedDialog(language, overview.received)
        } else {
            player.sendMessage(notOpenMessage(language, overview.schedule))
            mainDialog(language, overview)
        }
    }

    /** Loads [T] from the microservice, builds a dialog from it and shows it on the player's thread. */
    private fun <T> loadAndShow(player: Player, load: suspend () -> T, build: (String, T) -> Dialog) {
        plugin.launch {
            val outcome = rpcCall { load() }
            if (outcome !is RpcOutcome.Ok) return@launch player.sendTranslated("imp.common.unavailable")
            if (!player.isOnline) return@launch
            withContext(plugin.entityDispatcher(player)) { player.showDialog(build(player.language(), outcome.value)) }
        }
    }

    private fun mainDialog(language: String, overview: GiftOverview): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.main.title")) }
            body {
                plainMessage { append(translate(language, "imp.dialog.main.body")) }
                plainMessage { append(collectInfo(language, overview.schedule)) }
            }
        }
        type {
            multiAction {
                columns(1)
                action {
                    label { append(translate(language, "imp.dialog.main.new")) }
                    action { playerCallback { player -> player.showDialog(recipientDialog(language)) } }
                }
                action {
                    label { append(translate(language, "imp.dialog.main.sent", "count" to overview.sent.size)) }
                    action { playerCallback { player -> openSent(player) } }
                }
                action {
                    label { append(translate(language, "imp.dialog.main.received", "count" to overview.received.size)) }
                    action { playerCallback { player -> openReceived(player) } }
                }
                exitAction { label { append(translate(language, "imp.dialog.close")) } }
            }
        }
    }

    /** When gifts can be collected, as a line of the main menu. */
    private fun collectInfo(language: String, schedule: CollectSchedule): Component {
        val from = schedule.collectFrom ?: return translate(language, "imp.dialog.main.collect-unknown")
        return if (schedule.open) {
            translate(language, "imp.dialog.main.collect-open")
        } else {
            translate(language, "imp.dialog.main.collect-from", "date" to DateInput.format(from))
        }
    }

    private fun notOpenMessage(language: String, schedule: CollectSchedule): Component {
        val from = schedule.collectFrom ?: return translate(language, "imp.collect.not-open")
        return translate(language, "imp.collect.not-open-until", "date" to DateInput.format(from))
    }

    /** Asks for the recipient's name and whether the gift is anonymous, then opens the editor. */
    private fun recipientDialog(language: String, error: Component? = null, name: String = "", anonymous: Boolean = false): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.recipient.title")) }
            body {
                plainMessage { append(translate(language, "imp.dialog.recipient.body")) }
                if (error != null) plainMessage { append(error) }
            }
            input {
                text(NAME_KEY) {
                    label { append(translate(language, "imp.dialog.recipient.name")) }
                    initial(name)
                    maxLength(GiftLimits.MAX_NAME_LENGTH)
                }
                boolean(ANONYMOUS_KEY) {
                    label { append(translate(language, "imp.dialog.recipient.anonymous")) }
                    initial(anonymous)
                }
            }
        }
        type {
            confirmation {
                yes {
                    label { append(translate(language, "imp.dialog.next")) }
                    action {
                        customPlayerClick { response, player ->
                            val input = response.getText(NAME_KEY).orEmpty().trim()
                            val isAnonymous = response.getBoolean(ANONYMOUS_KEY) ?: false
                            chooseRecipient(player, language, input, isAnonymous)
                        }
                    }
                }
                no {
                    label { append(translate(language, "imp.dialog.back")) }
                    action { playerCallback { player -> openMain(player) } }
                }
            }
        }
    }

    /** Checks the typed recipient; shows the dialog again with the problem, or opens the editor. */
    private fun chooseRecipient(player: Player, language: String, input: String, anonymous: Boolean) {
        fun retry(key: String, name: String = input) = player.showDialog(
            recipientDialog(language, translate(language, key, "name" to name), input, anonymous),
        )

        val target = findPlayer(input) ?: return retry("imp.dialog.recipient.unknown")
        if (target.uniqueId == player.uniqueId) return retry("imp.dialog.recipient.self")
        val targetName = target.name ?: input

        plugin.launch {
            val outcome = rpcCall { giftRpc.hasGifted(player.uniqueId, target.uniqueId) }
            if (outcome !is RpcOutcome.Ok) return@launch player.sendTranslated("imp.common.unavailable")
            if (!player.isOnline) return@launch
            withContext(plugin.entityDispatcher(player)) {
                if (outcome.value) {
                    retry("imp.dialog.recipient.already-gifted", targetName)
                } else {
                    player.closeDialog()
                    GiftEditor.openNew(player, target.uniqueId, targetName, anonymous)
                }
            }
        }
    }

    /**
     * An online player, or one who has played on this server before. Names are resolved here, so a recipient
     * must have joined this server once.
     */
    private fun findPlayer(name: String): OfflinePlayer? {
        if (name.isEmpty() || name.length > GiftLimits.MAX_NAME_LENGTH) return null
        return Bukkit.getPlayerExact(name) ?: Bukkit.getOfflinePlayerIfCached(name)?.takeIf { it.hasPlayedBefore() }
    }

    private fun sentDialog(language: String, gifts: List<Gift>): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.sent.title")) }
            body {
                plainMessage {
                    append(translate(language, if (gifts.isEmpty()) "imp.dialog.sent.empty" else "imp.dialog.sent.body"))
                }
            }
        }
        type {
            multiAction {
                columns(1)
                gifts.sortedBy { it.recipientName.lowercase() }.forEach { gift ->
                    action {
                        label {
                            append(
                                translate(
                                    language,
                                    if (gift.collected) "imp.dialog.sent.entry-collected" else "imp.dialog.sent.entry-open",
                                    "recipient" to gift.recipientName,
                                ),
                            )
                        }
                        tooltip { append(giftTooltip(language, gift)) }
                        action {
                            playerCallback { player ->
                                if (gift.collected) {
                                    player.sendTranslated("imp.gift.already-collected", "recipient" to gift.recipientName)
                                    openSent(player)
                                } else {
                                    player.closeDialog()
                                    GiftEditor.openEdit(player, gift.id)
                                }
                            }
                        }
                    }
                }
                // A multi-action dialog needs at least one regular action, so an empty list gets "back" as one.
                if (gifts.isEmpty()) {
                    action {
                        label { append(translate(language, "imp.dialog.back")) }
                        action { playerCallback { player -> openMain(player) } }
                    }
                } else {
                    exitAction {
                        label { append(translate(language, "imp.dialog.back")) }
                        action { playerCallback { player -> openMain(player) } }
                    }
                }
            }
        }
    }

    private fun giftTooltip(language: String, gift: Gift): Component {
        val stacks = GiftItems.decode(gift.items).size
        return when {
            gift.collected -> translate(language, "imp.dialog.sent.tooltip-collected", "count" to stacks)
            gift.anonymous -> translate(language, "imp.dialog.sent.tooltip-open-anonymous", "count" to stacks)
            else -> translate(language, "imp.dialog.sent.tooltip-open", "count" to stacks)
        }
    }

    private fun receivedDialog(language: String, gifts: List<ReceivedGift>): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.received.title")) }
            body {
                plainMessage {
                    append(translate(language, if (gifts.isEmpty()) "imp.dialog.received.empty" else "imp.dialog.received.body"))
                }
            }
        }
        type {
            multiAction {
                columns(1)
                gifts.forEach { gift ->
                    action {
                        label {
                            val sender = gift.senderName
                            append(
                                if (sender == null) {
                                    translate(language, "imp.dialog.received.entry-anonymous")
                                } else {
                                    translate(language, "imp.dialog.received.entry", "sender" to sender)
                                },
                            )
                        }
                        tooltip { append(translate(language, "imp.dialog.received.tooltip")) }
                        action {
                            playerCallback { player ->
                                plugin.launch {
                                    GiftService.collect(player, gift)
                                    if (player.isOnline) openReceived(player)
                                }
                            }
                        }
                    }
                }
                // A multi-action dialog needs at least one regular action, so an empty list gets "back" as one.
                if (gifts.isEmpty()) {
                    action {
                        label { append(translate(language, "imp.dialog.back")) }
                        action { playerCallback { player -> openMain(player) } }
                    }
                } else {
                    exitAction {
                        label { append(translate(language, "imp.dialog.back")) }
                        action { playerCallback { player -> openMain(player) } }
                    }
                }
            }
        }
    }
}
