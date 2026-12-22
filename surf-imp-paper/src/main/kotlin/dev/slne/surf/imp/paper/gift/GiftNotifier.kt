package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.core.client.rpc.scheduleRpc
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.plugin
import java.util.UUID
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * Tells recipients about their gifts once they can collect them, and senders when a gift was collected. Only
 * players on this server are told; players elsewhere learn about their gifts on their next join here.
 */
object GiftNotifier {

    private val log = logger()
    private val opening = OpeningTracker()

    private val sound = Sound.sound(Key.key("entity.player.levelup"), Sound.Source.MASTER, 0.6f, 1.4f)

    /** "You received a gift", one line per gift naming the sender (or "anonymous"), and where to collect them. */
    fun received(player: Player, gifts: List<ReceivedGift>) {
        if (gifts.isEmpty()) return
        player.sendTranslated("imp.notify.received", "count" to gifts.size)
        gifts.forEach {
            val sender = it.senderName
            if (sender == null) {
                player.sendTranslated("imp.notify.entry-anonymous")
            } else {
                player.sendTranslated("imp.notify.entry", "sender" to sender)
            }
        }
        player.sendTranslated("imp.notify.hint")
        player.playSound(sound)
    }

    /** Recipients still to be told, because the lookup failed or has not run yet. */
    private val waiting = PendingNotifications()

    /** Tells [player] about the gifts they can collect; tried again with the next tick if that fails. */
    suspend fun notifyCollectable(player: Player) {
        waiting.add(listOf(player.uniqueId))
        flush()
    }

    /** Whether a joining player will be told by the announcement that is still to come. */
    val announcementPending get() = opening.announcementPending

    /**
     * Records whether collecting is open. When it just opened, every online recipient on this server learns
     * about their gifts.
     */
    suspend fun observeSchedule(open: Boolean) {
        if (opening.observe(open)) {
            log.atInfo().log("Collect date reached, notifying online recipients")
            waiting.add(Bukkit.getOnlinePlayers().map { it.uniqueId })
        }
        if (open) flush() else waiting.clear()
    }

    private suspend fun flush() = waiting.flush { id ->
        // Gone: they are told on their next join.
        val player = Bukkit.getPlayer(id) ?: return@flush true
        val outcome = rpcCall { giftRpc.findCollectable(id) } as? RpcOutcome.Ok ?: return@flush false
        if (player.isOnline) received(player, outcome.value)
        true
    }

    /** A gift sent after the collect date reaches its recipient right away, if they are on this server. */
    fun sent(recipient: UUID, giftId: ULong, senderName: String, anonymous: Boolean) {
        val player = Bukkit.getPlayer(recipient) ?: return
        if (!plugin.isEnabled) return
        plugin.launch {
            val schedule = rpcCall { scheduleRpc.getSchedule() } as? RpcOutcome.Ok ?: return@launch
            if (schedule.value.open) received(player, listOf(ReceivedGift(giftId, senderName.takeUnless { anonymous })))
        }
    }

    /** Tells the sender of a collected gift, if they are on this server. */
    fun collected(sender: UUID, recipientName: String) {
        Bukkit.getPlayer(sender)?.sendTranslated("imp.notify.collected", "recipient" to recipientName)
    }
}
