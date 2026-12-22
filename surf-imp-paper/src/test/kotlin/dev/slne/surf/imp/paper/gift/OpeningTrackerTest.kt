package dev.slne.surf.imp.paper.gift

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies that the opening of the collect date is announced exactly once per server. */
class OpeningTrackerTest {

    private val tracker = OpeningTracker()

    @Test
    fun `the change to open is announced once, whoever notices it second stays quiet`() {
        assertFalse(tracker.observe(false))

        assertTrue(tracker.observe(true))
        assertFalse(tracker.observe(true))
    }

    @Test
    fun `an already open date at startup is not announced`() {
        assertFalse(tracker.observe(true))
    }

    @Test
    fun `closing and opening again is announced again`() {
        tracker.observe(false)
        tracker.observe(true)
        tracker.observe(false)

        assertTrue(tracker.observe(true))
    }

    @Test
    fun `an announcement is pending only while the date is known to be closed`() {
        assertFalse(tracker.announcementPending)
        tracker.observe(false)
        assertTrue(tracker.announcementPending)
        tracker.observe(true)
        assertFalse(tracker.announcementPending)
    }
}
