package dev.slne.surf.imp.paper.random

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Remembers for [duration] who was found banned. Banned players are never given a gift, so they are among the
 * first of every draw and would be looked up each time. Everybody else is always looked up.
 */
class KnownBans(private val duration: Duration, private val timeSource: TimeSource = TimeSource.Monotonic) {

    /** When a player found banned has to be looked up again. */
    private val expiries = ConcurrentHashMap<UUID, TimeMark>()

    /** Whether [player] is banned, asking [lookup] unless they were found banned lately. */
    suspend fun isBanned(player: UUID, lookup: suspend (UUID) -> Boolean): Boolean {
        if (expiries[player]?.hasNotPassedNow() == true) return true
        val banned = lookup(player)
        if (banned) expiries[player] = timeSource.markNow() + duration else expiries.remove(player)
        return banned
    }
}
