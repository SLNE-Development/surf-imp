package dev.slne.surf.imp.microservice.logic

import java.time.Clock
import java.time.Instant

/** The microservice's only source of the current time; replaceable with a fixed [Clock] in tests. */
class ImpClock(private val clock: Clock = Clock.systemUTC()) {
    fun now(): Instant = clock.instant()
}
