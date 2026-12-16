package dev.slne.surf.imp.paper.time

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Verifies reading and showing collect dates in Europe/Berlin. */
class DateInputTest {

    @Test
    fun `winter time is UTC+1`() {
        assertEquals(Instant.parse("2026-12-24T17:00:00Z"), DateInput.parse(DateInput.EXAMPLE))
    }

    @Test
    fun `summer time is UTC+2`() {
        assertEquals(Instant.parse("2026-07-01T10:00:00Z"), DateInput.parse("2026-07-01T12:00"))
    }

    @Test
    fun `surrounding whitespace is ignored`() {
        assertEquals(Instant.parse("2026-12-24T17:00:00Z"), DateInput.parse("  2026-12-24T18:00 "))
    }

    @Test
    fun `invalid input gives null`() {
        assertNull(DateInput.parse("24.12.2026"))
        assertNull(DateInput.parse(""))
    }

    @Test
    fun `format shows local time`() {
        assertEquals("24.12.2026 18:00", DateInput.format(Instant.parse("2026-12-24T17:00:00Z")))
    }
}
