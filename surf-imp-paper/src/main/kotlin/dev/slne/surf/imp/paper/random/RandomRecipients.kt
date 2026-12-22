package dev.slne.surf.imp.paper.random

import dev.slne.surf.api.core.util.logger
import dev.slne.surf.core.api.SurfCoreApi
import dev.slne.surf.core.api.playtime.SurfPlaytimeApi
import dev.slne.surf.core.api.playtime.session.PlaytimeFilter
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.config.RandomRecipientConfig
import dev.slne.surf.imp.paper.journal.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import org.bukkit.Bukkit
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * Draws random recipients from the players who were active lately, as set in [RandomRecipientConfig]. Playtime
 * comes from surf-core, bans from the optional plugin surf-punish.
 */
object RandomRecipients {

    private const val PUNISH_PLUGIN = "surf-punish-paper"

    private val log = logger()

    /** How long the active players are reused, so repeated draws do not sum up a week of sessions each time. */
    private val CACHE_DURATION = 5.minutes

    private class ActivePlayers(
        val config: RandomRecipientConfig,
        val loadedAt: TimeSource.Monotonic.ValueTimeMark,
        val players: Set<UUID>,
    )

    /** False if surf-core runs without its playtime feature. */
    private val playtimeAvailable by lazy {
        try {
            SurfPlaytimeApi.INSTANCE
            true
        } catch (e: Exception) {
            log.atWarning().withCause(e).log("surf-core offers no playtime")
            false
        } catch (e: LinkageError) {
            log.atWarning().withCause(e).log("surf-core offers no playtime")
            false
        }
    }

    @Volatile
    private var cache: ActivePlayers? = null

    sealed interface Result {
        data class Drawn(val recipient: RecipientDraw.Recipient) : Result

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
        if (!playtimeAvailable) add("playtime feature of surf-core")
        if (config.excludeBanned && !Bukkit.getPluginManager().isPluginEnabled(PUNISH_PLUGIN)) add(PUNISH_PLUGIN)
    }

    /** Draws a recipient for a new gift of [sender]: never themselves or somebody they already gave a gift. */
    suspend fun draw(sender: UUID): Result {
        if (!isAvailable()) return Result.Unavailable
        val config = ImpConfig.getConfig().randomRecipient
        // Before asking for the sent gifts: a gift that is stored in between is then part of at least one of them.
        val pending = Operations.pendingRecipients(sender)
        val sent = rpcCall { giftRpc.findSent(sender) } as? RpcOutcome.Ok ?: return Result.Unavailable
        val excluded = sent.value.mapTo(mutableSetOf(sender)) { it.recipient } + pending

        return try {
            val recipient = RecipientDraw.draw(
                activePlayers(config), excluded, Random.Default,
                isBanned = { config.excludeBanned && BanLookup.isBanned(it) },
                nameOf = { SurfCoreApi.player(it).lastKnownName() },
            )
            if (recipient == null) Result.Nobody else Result.Drawn(recipient)
        } catch (e: TimeoutCancellationException) {
            unavailable(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unavailable(e)
        } catch (e: LinkageError) {
            // An incompatible version of surf-core or surf-punish.
            unavailable(e)
        }
    }

    private fun unavailable(cause: Throwable): Result {
        log.atWarning().withCause(cause).log("Could not draw a random recipient")
        return Result.Unavailable
    }

    private suspend fun activePlayers(config: RandomRecipientConfig): Set<UUID> {
        cache?.takeIf { it.config == config && it.loadedAt.elapsedNow() < CACHE_DURATION }?.let { return it.players }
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
