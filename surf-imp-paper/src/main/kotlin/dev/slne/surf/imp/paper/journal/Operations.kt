package dev.slne.surf.imp.paper.journal

import com.github.shynixn.mccoroutine.folia.launch
import com.github.shynixn.mccoroutine.folia.scope
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.api.core.util.runWithFixedDelay
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.gift.GiftBook
import dev.slne.surf.imp.paper.gift.GiftItems
import dev.slne.surf.imp.paper.gift.GiftNotifier
import dev.slne.surf.imp.paper.gift.GiftPackage
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.plugin
import dev.slne.surf.imp.paper.util.runOnThread
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * Carries out every item-moving call and hands the items to their owners. An operation is written to the
 * [Journal] before the microservice hears of it and repeated with the same id until it answers, so each stack
 * ends up with exactly one owner, even across lost replies and restarts.
 */
object Operations {

    private val log = logger()
    private val sound = Sound.sound(Key.key("entity.player.levelup"), Sound.Source.MASTER, 0.6f, 1.6f)

    private lateinit var journal: Journal
    private var job: Job? = null

    /** Ids of the operations being carried out right now. */
    private val running = ConcurrentHashMap.newKeySet<UUID>()

    /** Set while the plugin stops: nothing can be scheduled on a player's thread anymore. */
    @Volatile
    private var stopping = false

    fun start() {
        stopping = false
        journal = Journal(plugin.dataPath.resolve("journal")) { file, e ->
            log.atSevere().withCause(e).log("Unreadable journal entry %s", file)
        }
        job = plugin.scope.runWithFixedDelay(15.seconds, taskName = "imp-journal") { tick() }
    }

    /**
     * Gives the open operations a moment to finish and hands out what is waiting; what is left stays in the
     * journal for the next start. Must run on the thread that disables the plugin.
     */
    suspend fun shutdown() {
        // Enabling failed before the journal was opened.
        if (!::journal.isInitialized) return
        stopping = true
        job?.cancel()
        job = null
        withTimeoutOrNull(10.seconds) {
            runPending()
            while (running.isNotEmpty()) delay(50)
        }
        Bukkit.getOnlinePlayers().forEach { handOut(it) }
    }

    /** Whether an operation on gift [giftId] still waits for the microservice. */
    fun isPending(giftId: ULong): Boolean = journal.pending().any { it.op?.giftId == giftId }

    /** Whether a gift of [sender] to [recipient] still waits for the microservice. */
    fun isSendPending(sender: UUID, recipient: UUID): Boolean = recipient in pendingRecipients(sender)

    /** The players whose gift from [sender] still waits for the microservice. */
    fun pendingRecipients(sender: UUID): Set<UUID> =
        journal.pending().filter { it.player == sender }.mapNotNullTo(mutableSetOf(), ::sendRecipient)

    /**
     * The recipient of every gift that still waits for the microservice, whoever sent it; repeated if there are
     * several for the same player.
     */
    fun pendingSendRecipients(): List<UUID> = journal.pending().mapNotNull(::sendRecipient)

    private fun sendRecipient(entry: JournalEntry): UUID? = (entry.op as? PendingOp.Send)?.recipient

    /**
     * Writes [op] to the journal, then runs [take], which removes the items concerned from [player], saves the
     * player and carries the operation out. Must run on the player's thread.
     *
     * @return completes after the first attempt, whether or not the microservice answered (see [isPending]);
     * null if the journal could not be written, [take] did not run then
     */
    fun submit(player: Player, op: PendingOp, take: () -> Unit = {}): Job? {
        val id = UUID.randomUUID()
        try {
            journal.put(JournalEntry(id, player.uniqueId, op = op))
        } catch (e: Exception) {
            log.atSevere().withCause(e).log("Could not write the journal of %s", player.name)
            player.sendTranslated("imp.common.error")
            return null
        }
        take()
        player.saveData()
        // Nothing can be launched while the plugin is disabled; shutdown() takes care of it then.
        if (!plugin.isEnabled) return Job().apply { complete() }
        return plugin.launch { run(id, report = true) }
    }

    /** Returns [items] to [player], now or as soon as there is room. Must run on the player's thread. */
    fun give(player: Player, items: List<ItemStack>) {
        if (items.isEmpty()) return
        try {
            journal.put(JournalEntry(UUID.randomUUID(), player.uniqueId, parcel = listOf(GiftItems.encode(items))))
        } catch (e: Exception) {
            log.atSevere().withCause(e).log("Could not write the journal of %s", player.name)
            player.inventory.addItem(*items.toTypedArray()).values.forEach { player.world.dropItem(player.location, it) }
            return
        }
        handOut(player)
    }

    /**
     * Puts the waiting parcels of [player] into the inventory; what does not fit keeps waiting. Must run on the
     * player's thread. Returns whether anything was handed out.
     */
    fun handOut(player: Player): Boolean {
        // Items given to a dead player are lost on respawn.
        if (player.isDead) return false
        // Not any { }: it would stop at the first parcel that was handed out.
        val handedOut = journal.parcels(player.uniqueId).count { handOut(player, it) } > 0
        if (handedOut) player.saveData()
        return handedOut
    }

    /**
     * Puts the parcel [entry] into the inventory of [player], as far as it fits. If the journal cannot be
     * updated, the inventory is put back: the parcel is still in the journal and would be handed out again.
     */
    private fun handOut(player: Player, entry: JournalEntry): Boolean {
        val inventory = player.inventory
        val before = inventory.storageContents.map { it?.clone() }.toTypedArray()
        try {
            val items = entry.parcel.flatMap(GiftItems::decode)
            val amount = items.sumOf { it.amount }
            val rest = inventory.addItem(*items.map(ItemStack::clone).toTypedArray()).values.toList()
            if (rest.sumOf { it.amount } == amount && amount > 0) return false
            if (rest.isEmpty()) {
                journal.remove(entry.id)
            } else {
                journal.put(JournalEntry(entry.id, entry.player, parcel = listOf(GiftItems.encode(rest))))
            }
            return true
        } catch (e: Exception) {
            inventory.storageContents = before
            log.atSevere().withCause(e).log("Could not hand out journal entry %s to %s", entry.id, player.name)
            return false
        }
    }

    private suspend fun tick() {
        runPending()
        Bukkit.getOnlinePlayers().toList().forEach { player ->
            if (journal.parcels(player.uniqueId).isNotEmpty()) deliver(player.uniqueId, announce = true)
        }
    }

    private suspend fun runPending() = coroutineScope {
        journal.pending().forEach { launch { run(it.id, report = false) } }
    }

    private suspend fun deliver(playerId: UUID, announce: Boolean) {
        if (stopping) return
        val player = Bukkit.getPlayer(playerId) ?: return
        // Must not hang if the player just left: the journal would stop for everybody.
        player.runOnThread {
            if (handOut(player) && announce) player.sendTranslated("imp.return.delivered")
        }
    }

    /**
     * Asks the microservice about the operation [id] and turns its entry into the parcel that results. With
     * [report] the player learns if the answer has to be waited for.
     */
    private suspend fun run(id: UUID, report: Boolean) {
        if (!running.add(id)) return
        try {
            val entry = journal[id] ?: return
            val op = entry.op ?: return
            val settled = resolve(id, entry.player, op)
            val player = Bukkit.getPlayer(entry.player)
            if (settled == null) {
                if (report) player?.sendTranslated("imp.common.pending")
                return
            }

            if (settled.items.isEmpty()) {
                journal.remove(id)
            } else {
                journal.put(JournalEntry(id, entry.player, parcel = settled.items))
            }
            deliver(entry.player, announce = false)
            if (player != null) settled.tell(player)
        } catch (e: Exception) {
            log.atSevere().withCause(e).log("Could not finish journal entry %s", id)
        } finally {
            running.remove(id)
        }
    }

    /** What came out of an operation: the items its player gets, and what to tell them. */
    private class Settled(val items: List<ByteArray>, val tell: (Player) -> Unit)

    /** Null while the operation cannot be finished yet; it is tried again later. */
    private suspend fun resolve(id: UUID, playerId: UUID, op: PendingOp): Settled? = when (op) {
        is PendingOp.Send -> answer {
            giftRpc.create(
                id, playerId, op.senderName, op.recipient, op.recipientName, op.items, op.itemCount, op.anonymous,
                op.message,
            )
        }?.let { result ->
            if (result is CreateGiftResult.Success) GiftNotifier.sent(op.recipient, result.giftId, op.senderName, op.anonymous)
            Settled(op.settle(result)) { player ->
                val key = when (result) {
                    is CreateGiftResult.Success -> if (op.anonymous) "imp.gift.sent-anonymous" else "imp.gift.sent"
                    CreateGiftResult.AlreadyGifted -> "imp.gift.already-gifted"
                    CreateGiftResult.SelfGift -> "imp.dialog.recipient.self"
                    CreateGiftResult.Empty -> "imp.gift.empty"
                    CreateGiftResult.TooLarge -> "imp.gift.too-large"
                    CreateGiftResult.InvalidName -> "imp.common.error"
                    CreateGiftResult.Ended -> "imp.gift.ended"
                }
                player.sendTranslated(key, "recipient" to op.recipientName)
            }
        }

        is PendingOp.Save -> answer {
            giftRpc.saveEdit(id, op.giftId, op.lockToken, op.content, op.itemCount, op.anonymous, op.message)
        }?.let { result ->
            Settled(op.settle(result)) { player ->
                val key = when (result) {
                    SaveGiftResult.Saved -> "imp.gift.saved"
                    SaveGiftResult.TooLarge -> "imp.gift.edit-too-large"
                    SaveGiftResult.Ended -> "imp.gift.save-ended"
                    SaveGiftResult.Empty, SaveGiftResult.LockLost -> "imp.gift.lock-lost"
                }
                player.sendTranslated(key, "recipient" to op.recipientName)
            }
        }

        is PendingOp.Withdraw -> answer { giftRpc.withdraw(id, op.giftId, op.lockToken) }?.let { result ->
            Settled(op.settle(result)) { player ->
                val key = if (result == WithdrawGiftResult.Withdrawn) op.messageKey else "imp.gift.lock-lost"
                player.sendTranslated(key, "recipient" to op.recipientName)
            }
        }

        is PendingOp.Collect -> answer { giftRpc.collect(id, op.giftId, playerId) }?.let { collected(playerId, op, it) }

        is PendingOp.Unwrap -> answer { giftRpc.openPackage(id, op.giftId, playerId) }?.let { unwrapped(op, it) }
    }

    private fun collected(playerId: UUID, op: PendingOp.Collect, result: CollectGiftResult): Settled? = when (result) {
        is CollectGiftResult.Success -> {
            // Built now, so it names the sender as the gift was when it was collected.
            val item = GiftPackage.create(op.language, op.giftId, playerId, op.playerName, result.senderName)
            if (item == null) {
                // The gift stays pending until the configured item exists again.
                log.atSevere().log("Nexo item '%s' of the config does not exist", ImpConfig.getConfig().packageItemId)
                null
            } else {
                GiftNotifier.collected(result.sender, result.recipientName)
                Settled(listOf(GiftItems.encode(listOf(item)))) { it.sendTranslated("imp.collect.success") }
            }
        }
        CollectGiftResult.NotOpen -> Settled(emptyList()) { it.sendTranslated("imp.collect.not-open") }
        CollectGiftResult.NotFound -> Settled(emptyList()) { it.sendTranslated("imp.gift.gone") }
        CollectGiftResult.Busy -> Settled(emptyList()) { it.sendTranslated("imp.collect.busy") }
    }

    private fun unwrapped(op: PendingOp.Unwrap, result: OpenGiftResult): Settled = when (result) {
        is OpenGiftResult.Success -> {
            val book = GiftBook.create(op.language, result.senderName, op.playerName, result.message)
            val items = listOfNotNull(result.items, book?.let { GiftItems.encode(listOf(it)) })
            Settled(items) { player ->
                val sender = result.senderName
                if (sender == null) {
                    player.sendTranslated("imp.package.opened-anonymous")
                } else {
                    player.sendTranslated("imp.package.opened", "sender" to sender)
                }
                if (result.message.isNotEmpty()) player.sendTranslated("imp.package.book-hint")
                player.playSound(sound)
            }
        }
        // The package goes back: whether it still works is for the microservice to decide.
        OpenGiftResult.NotFound -> Settled(listOf(op.packageItem)) { it.sendTranslated("imp.package.gone") }
    }

    private suspend fun <T> answer(call: suspend () -> T): T? = (rpcCall { call() } as? RpcOutcome.Ok)?.value
}
