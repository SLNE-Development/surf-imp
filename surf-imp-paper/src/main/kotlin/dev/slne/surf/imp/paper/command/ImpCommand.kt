package dev.slne.surf.imp.paper.command

import dev.jorel.commandapi.arguments.ArgumentSuggestions
import dev.jorel.commandapi.kotlindsl.commandTree
import dev.jorel.commandapi.kotlindsl.greedyStringArgument
import dev.jorel.commandapi.kotlindsl.literalArgument
import dev.jorel.commandapi.kotlindsl.stringArgument
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.api.paper.command.executors.anyExecutorSuspend
import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.gift.GiftNotifier
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.npc.ImpNpcs
import dev.slne.surf.imp.paper.random.RandomRecipients
import dev.slne.surf.imp.paper.time.DateInput
import dev.slne.surf.imp.paper.util.ImpPermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.kyori.adventure.audience.Audience
import java.io.UncheckedIOException
import java.time.Instant

/** `/imp`: staff commands to link surf-npc NPCs to the imp, set the network-wide collect and end date and reload the config. */
fun impCommand() = commandTree("imp") {
    withPermission(ImpPermissions.COMMAND_IMP)

    // The bare command shows the same as "info", so it needs the same permission.
    anyExecutorSuspend { sender, _ ->
        if (sender.hasPermission(ImpPermissions.COMMAND_INFO)) {
            sender.showInfo()
        } else {
            sender.sendTranslated("imp.command.no-permission")
        }
    }

    literalArgument("info") {
        withPermission(ImpPermissions.COMMAND_INFO)
        anyExecutorSuspend { sender, _ -> sender.showInfo() }
    }

    // npc <npc> [remove]: links a surf-npc NPC to the imp or removes the link
    literalArgument("npc") {
        withPermission(ImpPermissions.COMMAND_NPC)
        stringArgument("npc") {
            replaceSuggestions(ArgumentSuggestions.strings { ImpNpcs.names().toTypedArray() })
            anyExecutorSuspend { sender, args -> sender.linkNpc(args["npc"] as String) }
            literalArgument("remove") {
                anyExecutorSuspend { sender, args -> sender.unlinkNpc(args["npc"] as String) }
            }
        }
    }

    // date <yyyy-MM-ddTHH:mm|none>
    literalArgument("date") {
        withPermission(ImpPermissions.COMMAND_DATE)
        greedyStringArgument("date") {
            anyExecutorSuspend { sender, args -> sender.setDate(args["date"] as String) }
        }
    }

    // end <yyyy-MM-ddTHH:mm|none>: from then on no new gifts and no changes
    literalArgument("end") {
        withPermission(ImpPermissions.COMMAND_END)
        greedyStringArgument("date") {
            anyExecutorSuspend { sender, args -> sender.setEnd(args["date"] as String) }
        }
    }

    // reload: reads config.yml again
    literalArgument("reload") {
        withPermission(ImpPermissions.COMMAND_RELOAD)
        anyExecutorSuspend { sender, _ -> sender.reloadConfig() }
    }
}

private suspend fun Audience.reloadConfig() {
    try {
        withContext(Dispatchers.IO) { ImpConfig.reloadFromFile() }
    } catch (_: UncheckedIOException) {
        // The config manager logs the cause and keeps the previous config.
        return sendTranslated("imp.command.reload.failed")
    }
    RandomRecipients.logProblems()
    sendTranslated("imp.command.reload.success")
}

/** The date of [input], null for "none". Reports an invalid date and calls [invalid]. */
private inline fun Audience.parseDate(input: String, invalid: () -> Nothing): Instant? {
    if (input.trim().equals("none", ignoreCase = true)) return null
    return DateInput.parse(input) ?: run {
        sendTranslated("imp.command.date.invalid", "input" to input, "example" to DateInput.EXAMPLE)
        invalid()
    }
}

private suspend fun Audience.setEnd(input: String) {
    val createUntil = parseDate(input) { return }
    val schedule = rpcCall { scheduleRpc.setCreateUntil(createUntil) } as? RpcOutcome.Ok
        ?: return sendTranslated("imp.common.unavailable")
    when {
        createUntil == null -> sendTranslated("imp.command.end.cleared")
        schedule.value.ended -> sendTranslated("imp.command.end.set-passed", "date" to DateInput.format(createUntil))
        else -> sendTranslated("imp.command.end.set", "date" to DateInput.format(createUntil))
    }
}

private suspend fun Audience.setDate(input: String) {
    val collectFrom = parseDate(input) { return }

    val before = rpcCall { scheduleRpc.getSchedule() } as? RpcOutcome.Ok
        ?: return sendTranslated("imp.common.unavailable")
    val after = rpcCall { scheduleRpc.setCollectFrom(collectFrom) } as? RpcOutcome.Ok
        ?: return sendTranslated("imp.common.unavailable")

    if (collectFrom == null) {
        sendTranslated("imp.command.date.cleared")
    } else {
        sendTranslated("imp.command.date.set", "date" to DateInput.format(collectFrom))
    }
    // A date in the past opens collecting right away; the ticker would only notice it on its next run.
    GiftNotifier.observeSchedule(before.value.open)
    GiftNotifier.observeSchedule(after.value.open)
}

private suspend fun Audience.showInfo() {
    val stats = rpcCall { scheduleRpc.stats() } as? RpcOutcome.Ok
    if (stats == null) {
        sendTranslated("imp.common.unavailable")
    } else {
        showSchedule(stats.value.schedule)
        sendTranslated("imp.command.info.gifts", "open" to stats.value.open, "collected" to stats.value.collected)
    }

    val npcs = ImpNpcs.linked()
    if (npcs.isEmpty()) {
        sendTranslated("imp.command.info.npc-none")
    } else {
        sendTranslated("imp.command.info.npc", "npcs" to npcs.joinToString(", "))
    }
}

private fun Audience.showSchedule(schedule: CollectSchedule) {
    val from = schedule.collectFrom
    when {
        from == null -> sendTranslated("imp.command.info.date-none")
        schedule.open -> sendTranslated("imp.command.info.date-open", "date" to DateInput.format(from))
        else -> sendTranslated("imp.command.info.date-pending", "date" to DateInput.format(from))
    }
    val until = schedule.createUntil
    when {
        until == null -> sendTranslated("imp.command.info.end-none")
        schedule.ended -> sendTranslated("imp.command.info.end-passed", "date" to DateInput.format(until))
        else -> sendTranslated("imp.command.info.end-pending", "date" to DateInput.format(until))
    }
}

private fun Audience.linkNpc(name: String) {
    val npc = ImpNpcs.find(name) ?: return sendTranslated("imp.command.npc.unknown", "npc" to name)
    if (ImpNpcs.isImp(npc)) return sendTranslated("imp.command.npc.already-linked", "npc" to name)
    try {
        ImpNpcs.link(npc)
    } catch (e: Exception) {
        log.atWarning().withCause(e).log("Could not link NPC %s to the imp", name)
        return sendTranslated("imp.common.error")
    }
    sendTranslated("imp.command.npc.linked", "npc" to name)
}

private fun Audience.unlinkNpc(name: String) {
    val npc = ImpNpcs.find(name) ?: return sendTranslated("imp.command.npc.unknown", "npc" to name)
    if (!ImpNpcs.isImp(npc)) return sendTranslated("imp.command.npc.not-linked", "npc" to name)
    try {
        ImpNpcs.unlink(npc)
    } catch (e: Exception) {
        log.atWarning().withCause(e).log("Could not unlink NPC %s from the imp", name)
        return sendTranslated("imp.common.error")
    }
    sendTranslated("imp.command.npc.unlinked", "npc" to name)
}

private val log = logger()
