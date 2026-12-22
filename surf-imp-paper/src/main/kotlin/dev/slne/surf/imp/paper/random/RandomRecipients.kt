package dev.slne.surf.imp.paper.random

import dev.slne.surf.api.core.util.logger
import dev.slne.surf.core.api.SurfCoreApi
import dev.slne.surf.core.api.feature.SurfFeatures
import dev.slne.surf.core.api.playtime.SurfPlaytimeApi
import dev.slne.surf.core.api.playtime.session.PlaytimeFilter
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.config.RandomRecipientConfig
import dev.slne.surf.imp.paper.journal.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.bukkit.Bukkit
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Draws random recipients from the players who were active lately, as set in [RandomRecipientConfig]; those who
 * were given the fewest gifts come first. Playtime comes from surf-core, bans from the optional plugin
 * surf-punish.
 */
object RandomRecipients {

    private const val PUNISH_PLUGIN = "surf-punish-paper"

    private val log = logger()

    /** How long the active players are reused, so repeated draws do not sum up a week of sessions each time. */
    private val CACHE_DURATION = 5.minutes

    /** How long loading the playtime may take, including the wait for another draw that is loading it. */
    private val PLAYTIME_TIMEOUT = 30.seconds

    /** How long a draw may take, including the wait for the draws before it. */
    private val DRAW_TIMEOUT = 15.seconds

    private val reservations = Reservations()
    private val knownBans = KnownBans(5.minutes)

    /** Held from counting the gifts to reserving the drawn player, so the next draw counts the reservation. */
    private val drawLock = Mutex()

    private class ActivePlayers(
        val config: RandomRecipientConfig,
        val loadedAt: TimeSource.Monotonic.ValueTimeMark,
        val players: Set<UUID>,
    )

    /** Held while loading [cache], so draws at the same time load it only once. */
    private val cacheLock = Mutex()

    @Volatile
    private var cache: ActivePlayers? = null

    sealed interface Result {
        /** The caller must release [reservation] once the gift was submitted or given up. */
        class Drawn(val recipient: RecipientDraw.Recipient, val reservation: Reservations.Reservation) : Result

        /** Nobody fulfils the conditions, or the sender already gave all of them a gift. */
        data object Nobody : Result

        /** Playtime, bans or gifts could not be looked up; the cause is logged. */
        data object Unavailable : Result
    }

    /** Whether players can be offered a random recipient on this server. */
    fun isAvailable(): Boolean {
        val config = ImpConfig.getConfig().randomRecipient
        return config.enabled && missing(config).isEmpty()
    }

    /** Logs why random recipients are switched on but cannot be offered; call after the config was loaded. */
    fun logProblems() {
        val config = ImpConfig.getConfig().randomRecipient
        if (!config.enabled) return
        val missing = missing(config)
        if (missing.isNotEmpty()) {
            log.atWarning().log("Random recipients are enabled but not offered, missing: %s", missing.joinToString())
        }
        if (config.servers.isEmpty()) {
            log.atWarning().log("Random recipients are enabled without any server, so nobody can be drawn")
        }
    }

    private fun missing(config: RandomRecipientConfig): List<String> = buildList {
        if (!SurfFeatures.isEnabled("playtime")) add("playtime feature of surf-core")
        if (config.excludeBanned && !Bukkit.getPluginManager().isPluginEnabled(PUNISH_PLUGIN)) add(PUNISH_PLUGIN)
    }

    /** Draws a recipient for a new gift of [sender]: never themselves or somebody they already gave a gift. */
    suspend fun draw(sender: UUID): Result {
        if (!isAvailable()) return Result.Unavailable
        val config = ImpConfig.getConfig().randomRecipient
        var reservation: Reservations.Reservation? = null
        return try {
            val candidates = activePlayers(config)
            withTimeout(DRAW_TIMEOUT) {
                drawLock.withLock {
                    // Inside the lock: the sender may have sent a gift while this draw was waiting.
                    val excluded = excludedFor(sender) ?: return@withLock Result.Unavailable
                    val received = receivedCounts() ?: return@withLock Result.Unavailable
                    val recipient = RecipientDraw.draw(
                        candidates, excluded, received, Random.Default,
                        isBanned = { config.excludeBanned && knownBans.isBanned(it) { id -> BanLookup.isBanned(id) } },
                        nameOf = { SurfCoreApi.player(it).lastKnownName() },
                    ) ?: return@withLock Result.Nobody
                    Result.Drawn(recipient, reservations.reserve(recipient.id).also { reservation = it })
                }
            }
        } catch (e: Throwable) {
            // The timeout can still strike right after the player was reserved.
            reservation?.release()
            if (e is VirtualMachineError) throw e
            // Only rethrown if this coroutine was cancelled, not for a timeout or a cancelled lookup.
            if (e is CancellationException) currentCoroutineContext().ensureActive()
            // Any Throwable: surf-rabbitmq reports errors it cannot rebuild as one, and an incompatible
            // version of surf-core or surf-punish causes a LinkageError.
            unavailable(e)
        }
    }

    /** [sender] and everyone they already gave a gift; null if the microservice does not answer. */
    private suspend fun excludedFor(sender: UUID): Set<UUID>? {
        // Before asking for the sent gifts: a gift that is stored in between is then part of at least one of them.
        val pending = Operations.pendingRecipients(sender)
        val sent = rpcCall { giftRpc.findSent(sender) } as? RpcOutcome.Ok ?: return null
        return sent.value.mapTo(mutableSetOf(sender)) { it.recipient } + pending
    }

    /**
     * The gifts of every player, including those being packed or sent on this server; null if the microservice
     * does not answer.
     */
    private suspend fun receivedCounts(): Map<UUID, Int>? {
        // In the order a gift passes through, so one that moves on in between is counted twice rather than never.
        val underway = reservations.recipients() + Operations.pendingSendRecipients()
        val stored = rpcCall { giftRpc.receivedCounts() } as? RpcOutcome.Ok ?: return null
        return RecipientDraw.countGifts(stored.value, underway)
    }

    private fun unavailable(cause: Throwable): Result {
        log.atWarning().withCause(cause).log("Could not draw a random recipient")
        return Result.Unavailable
    }

    private suspend fun activePlayers(config: RandomRecipientConfig): Set<UUID> = cachedPlayers(config)
        ?: withTimeout(PLAYTIME_TIMEOUT) {
            cacheLock.withLock { cachedPlayers(config) ?: loadActivePlayers(config) }
        }

    private fun cachedPlayers(config: RandomRecipientConfig): Set<UUID>? =
        cache?.takeIf { it.config == config && it.loadedAt.elapsedNow() < CACHE_DURATION }?.players

    private suspend fun loadActivePlayers(config: RandomRecipientConfig): Set<UUID> {
        // PlaytimeFilter uses the local clock of the server.
        val now = LocalDateTime.now()
        val from = now.minusDays(config.withinDays.coerceAtLeast(1).toLong())
        val playtime = SurfPlaytimeApi.getPlaytimePerPlayer(PlaytimeFilter(from, now, servers = config.servers.toSet()))
        if (playtime.isEmpty()) {
            log.atWarning().log(
                "No playtime found on %s. Playtime is stored under the server-display-name of surf-core, case-sensitive",
                config.servers,
            )
        }
        val players = RecipientDraw.eligible(playtime, TimeUnit.HOURS.toSeconds(config.minPlaytimeHours.toLong()))
        cache = ActivePlayers(config, TimeSource.Monotonic.markNow(), players)
        return players
    }
}
