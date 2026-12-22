@file:Suppress("UnstableApiUsage")

package dev.slne.surf.imp.paper.gui

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.api.paper.dialog.base
import dev.slne.surf.api.paper.dialog.builder.DialogInputBuilder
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
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
import dev.slne.surf.imp.paper.gift.GiftService
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.i18n.translate
import dev.slne.surf.imp.paper.journal.Operations
import dev.slne.surf.imp.paper.plugin
import dev.slne.surf.imp.paper.random.RandomRecipients
import dev.slne.surf.imp.paper.util.runOnThread
import dev.slne.surf.imp.paper.time.DateInput
import io.papermc.paper.dialog.Dialog
import kotlinx.coroutines.Dispatchers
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
    private const val MESSAGE_KEY = "message"

    /** Loads the player's overview from the microservice and shows the main menu. */
    fun openMain(player: Player) = loadAndShow(player, { giftRpc.overview(player.uniqueId) }) { language, overview ->
        mainDialog(language, overview)
    }

    /** Shows the gifts the player sent; open ones can be edited from there, or taken back after the end date. */
    fun openSent(player: Player) = loadAndShow(
        player,
        { scheduleRpc.getSchedule() to giftRpc.findSent(player.uniqueId) },
    ) { language, (schedule, gifts) -> sentDialog(language, gifts, schedule.ended) }

    /** Shows the gifts the player can collect, or tells them they cannot collect yet. */
    fun openReceived(player: Player) = loadAndShow(
        player,
        { giftRpc.overview(player.uniqueId) to giftRpc.findCollectable(player.uniqueId) },
    ) { language, (overview, received) ->
        if (overview.schedule.open) {
            receivedDialog(language, received)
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
                val body = if (overview.schedule.ended) "imp.dialog.main.body-ended" else "imp.dialog.main.body"
                plainMessage { append(translate(language, body)) }
                plainMessage { append(collectInfo(language, overview.schedule)) }
                endInfo(language, overview.schedule)?.let { plainMessage { append(it) } }
            }
        }
        type {
            multiAction {
                columns(1)
                if (!overview.schedule.ended) {
                    action {
                        label { append(translate(language, "imp.dialog.main.new")) }
                        action { playerCallback { player -> player.showDialog(recipientDialog(language)) } }
                    }
                    if (RandomRecipients.isAvailable()) {
                        action {
                            label { append(translate(language, "imp.dialog.main.random")) }
                            action { playerCallback { player -> player.showDialog(randomDialog(language)) } }
                        }
                    }
                }
                action {
                    label { append(translate(language, "imp.dialog.main.sent", "count" to overview.sentCount)) }
                    action { playerCallback { player -> openSent(player) } }
                }
                action {
                    label { append(translate(language, "imp.dialog.main.received", "count" to overview.receivedCount)) }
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

    /** Until when gifts can be created, or that it is over; null while no end is set. */
    private fun endInfo(language: String, schedule: CollectSchedule): Component? {
        val until = schedule.createUntil ?: return null
        return if (schedule.ended) {
            translate(language, "imp.dialog.main.ended")
        } else {
            translate(language, "imp.dialog.main.create-until", "date" to DateInput.format(until))
        }
    }

    private fun notOpenMessage(language: String, schedule: CollectSchedule): Component {
        val from = schedule.collectFrom ?: return translate(language, "imp.collect.not-open")
        return translate(language, "imp.collect.not-open-until", "date" to DateInput.format(from))
    }

    /** Asks for the recipient's name and whether the gift is anonymous, then opens the editor. */
    private fun recipientDialog(
        language: String,
        error: Component? = null,
        name: String = "",
        anonymous: Boolean = false,
        message: String = "",
    ): Dialog = dialog {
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
                text(MESSAGE_KEY) { messageInput(language, message) }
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
                            val message = response.getText(MESSAGE_KEY).orEmpty().trim()
                            chooseRecipient(player, language, input, isAnonymous, message)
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

    /** Asks whether the gift for a random player is anonymous, then draws the player and opens the editor. */
    private fun randomDialog(language: String): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.random.title")) }
            body { plainMessage { append(translate(language, "imp.dialog.random.body")) } }
            input {
                boolean(ANONYMOUS_KEY) {
                    label { append(translate(language, "imp.dialog.recipient.anonymous")) }
                    initial(false)
                }
                text(MESSAGE_KEY) { messageInput(language, "") }
            }
        }
        type {
            confirmation {
                yes {
                    label { append(translate(language, "imp.dialog.next")) }
                    action {
                        customPlayerClick { response, player ->
                            val isAnonymous = response.getBoolean(ANONYMOUS_KEY) ?: false
                            val message = response.getText(MESSAGE_KEY).orEmpty().trim()
                            drawRecipient(player, isAnonymous, message)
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

    /** Draws a random recipient and opens the editor, which does not tell who it is. */
    private fun drawRecipient(player: Player, anonymous: Boolean, message: String) {
        plugin.launch {
            val schedule = rpcCall { scheduleRpc.getSchedule() }
            if (schedule !is RpcOutcome.Ok) return@launch player.sendTranslated("imp.common.unavailable")
            if (schedule.value.ended) return@launch player.sendTranslated("imp.gift.create-ended")

            player.sendTranslated("imp.gift.random-drawing")
            val drawn = when (val result = RandomRecipients.draw(player.uniqueId)) {
                is RandomRecipients.Result.Drawn -> result
                RandomRecipients.Result.Nobody -> return@launch player.sendTranslated("imp.gift.random-nobody")
                RandomRecipients.Result.Unavailable -> return@launch player.sendTranslated("imp.common.unavailable")
            }
            var opened = false
            try {
                if (!player.isOnline) return@launch
                player.runOnThread {
                    player.closeDialog()
                    val (id, name) = drawn.recipient
                    opened = GiftEditor.openNew(player, id, name, shownName = null, anonymous, message, drawn.reservation)
                }
            } finally {
                // Once opened, the editor releases it when it closes.
                if (!opened) drawn.reservation.release()
            }
        }
    }

    /** Checks the typed recipient; shows the dialog again with the problem, or opens the editor. */
    private fun chooseRecipient(player: Player, language: String, input: String, anonymous: Boolean, message: String) {
        fun retry(key: String, name: String = input) = player.showDialog(
            recipientDialog(language, translate(language, key, "name" to name), input, anonymous, message),
        )

        plugin.launch {
            val target = findPlayer(input)
            if (!player.isOnline) return@launch
            if (target == null || target.uniqueId == player.uniqueId) {
                val key = if (target == null) "imp.dialog.recipient.unknown" else "imp.dialog.recipient.self"
                withContext(plugin.entityDispatcher(player)) { retry(key) }
                return@launch
            }
            val targetName = target.name ?: input

            val outcome = rpcCall {
                scheduleRpc.getSchedule().ended to giftRpc.hasGifted(player.uniqueId, target.uniqueId)
            }
            if (outcome !is RpcOutcome.Ok) return@launch player.sendTranslated("imp.common.unavailable")
            val (ended, alreadyGifted) = outcome.value
            if (ended) return@launch player.sendTranslated("imp.gift.create-ended")
            if (!player.isOnline) return@launch
            withContext(plugin.entityDispatcher(player)) {
                when {
                    alreadyGifted -> retry("imp.dialog.recipient.already-gifted", targetName)
                    Operations.isSendPending(player.uniqueId, target.uniqueId) ->
                        retry("imp.dialog.recipient.pending", targetName)
                    else -> {
                        player.closeDialog()
                        GiftEditor.openNew(player, target.uniqueId, targetName, targetName, anonymous, message)
                    }
                }
            }
        }
    }

    /**
     * An online player, or one who has played on this server before. Names are resolved here, so a recipient
     * must have joined this server once.
     */
    private suspend fun findPlayer(name: String): OfflinePlayer? {
        if (name.isEmpty() || name.length > GiftLimits.MAX_NAME_LENGTH) return null
        val known = Bukkit.getPlayerExact(name) ?: Bukkit.getOfflinePlayerIfCached(name)
            // Not cached anymore: may ask the profile service, so off the server threads.
            ?: withContext(Dispatchers.IO) { Bukkit.getOfflinePlayer(name) }
        return known.takeIf { it.isOnline || it.hasPlayedBefore() }
    }

    private fun sentDialog(language: String, gifts: List<Gift>, ended: Boolean): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.sent.title")) }
            body {
                plainMessage {
                    val key = when {
                        gifts.isEmpty() -> "imp.dialog.sent.empty"
                        ended -> "imp.dialog.sent.body-ended"
                        else -> "imp.dialog.sent.body"
                    }
                    append(translate(language, key))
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
                                when {
                                    gift.collected -> {
                                        player.sendTranslated("imp.gift.already-collected", "recipient" to gift.recipientName)
                                        openSent(player)
                                    }
                                    ended -> player.showDialog(takeBackDialog(language, gift))
                                    else -> player.showDialog(giftDialog(language, gift))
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

    /** The text field for the sender's message. */
    private fun DialogInputBuilder.TextDialogInput.messageInput(language: String, message: String) {
        label { append(translate(language, "imp.dialog.message.label")) }
        initial(message)
        maxLength(GiftLimits.MAX_MESSAGE_LENGTH)
        multiline(maxLines = 12, height = 100)
        width(300)
    }

    /** What to change about an open gift: its contents or its message. */
    private fun giftDialog(language: String, gift: Gift): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.gift.title", "recipient" to gift.recipientName)) }
        }
        type {
            multiAction {
                columns(1)
                action {
                    label { append(translate(language, "imp.dialog.gift.contents")) }
                    action {
                        playerCallback { player ->
                            player.closeDialog()
                            GiftEditor.openEdit(player, gift.id)
                        }
                    }
                }
                action {
                    label { append(translate(language, "imp.dialog.gift.message")) }
                    action { playerCallback { player -> player.showDialog(messageDialog(language, gift)) } }
                }
                exitAction {
                    label { append(translate(language, "imp.dialog.back")) }
                    action { playerCallback { player -> openSent(player) } }
                }
            }
        }
    }

    /** After the end date an open gift can only be taken back; asks before doing so. */
    private fun takeBackDialog(language: String, gift: Gift): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.gift.title", "recipient" to gift.recipientName)) }
            body {
                plainMessage {
                    append(translate(language, "imp.dialog.take-back.body", "recipient" to gift.recipientName))
                }
            }
        }
        type {
            confirmation {
                yes {
                    label { append(translate(language, "imp.dialog.take-back.confirm")) }
                    action {
                        playerCallback { player ->
                            plugin.launch {
                                GiftService.takeBack(player, gift.id)
                                // Without an answer yet, the list would still offer the gift.
                                if (player.isConnected && !Operations.isPending(gift.id)) openSent(player)
                            }
                        }
                    }
                }
                no {
                    label { append(translate(language, "imp.dialog.back")) }
                    action { playerCallback { player -> openSent(player) } }
                }
            }
        }
    }

    private fun messageDialog(language: String, gift: Gift): Dialog = dialog {
        base {
            title { append(translate(language, "imp.dialog.message.title", "recipient" to gift.recipientName)) }
            input {
                text(MESSAGE_KEY) { messageInput(language, gift.message) }
            }
        }
        type {
            confirmation {
                yes {
                    label { append(translate(language, "imp.dialog.message.save")) }
                    action {
                        customPlayerClick { response, player ->
                            val message = response.getText(MESSAGE_KEY).orEmpty().trim()
                            plugin.launch {
                                GiftService.saveMessage(player, gift.id, message)
                                if (player.isOnline) openSent(player)
                            }
                        }
                    }
                }
                no {
                    label { append(translate(language, "imp.dialog.back")) }
                    action { playerCallback { player -> openSent(player) } }
                }
            }
        }
    }

    private fun giftTooltip(language: String, gift: Gift): Component {
        val stacks = gift.itemCount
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
                                    // Without an answer yet, the list would still offer the gift.
                                    if (player.isConnected && !Operations.isPending(gift.id)) openReceived(player)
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
