package dev.slne.surf.imp.paper.random

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The drawn recipients whose gift is still being packed on this server. Safe to use from any thread. */
class Reservations {

    private val open = ConcurrentHashMap.newKeySet<Reservation>()

    fun reserve(recipient: UUID): Reservation = Reservation(recipient).also(open::add)

    /** The recipient of every open reservation, repeated if there are several for the same player. */
    fun recipients(): List<UUID> = open.map { it.recipient }

    /** Counts as a gift for [recipient] until it is released. */
    inner class Reservation internal constructor(val recipient: UUID) {

        /** Ends the reservation; does nothing if it ended already. */
        fun release() {
            open.remove(this)
        }
    }
}
