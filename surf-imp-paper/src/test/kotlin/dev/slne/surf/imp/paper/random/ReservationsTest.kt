package dev.slne.surf.imp.paper.random

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class ReservationsTest {

    private val alice = UUID(0, 1)
    private val bob = UUID(0, 2)
    private val reservations = Reservations()

    @Test
    fun `every reservation counts`() {
        repeat(2) { reservations.reserve(alice) }
        reservations.reserve(bob)
        assertEquals(listOf(alice, alice, bob), reservations.recipients().sorted())
    }

    @Test
    fun `releasing twice frees only the own reservation`() {
        val first = reservations.reserve(alice)
        reservations.reserve(alice)
        repeat(2) { first.release() }
        assertEquals(listOf(alice), reservations.recipients())
    }
}
