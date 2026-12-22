package dev.slne.surf.imp.paper.random

import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class KnownBansTest {

    private val alice = UUID(0, 1)
    private val time = TestTimeSource()
    private val bans = KnownBans(5.minutes, time)
    private var banned = false
    private var lookups = 0

    private fun isBanned() = runBlocking {
        bans.isBanned(alice) {
            lookups++
            banned
        }
    }

    @Test
    fun `a new ban is noticed at once`() {
        assertFalse(isBanned())
        banned = true
        assertTrue(isBanned())
    }

    @Test
    fun `a banned player is looked up again only after the duration`() {
        banned = true
        repeat(3) { assertTrue(isBanned()) }
        assertEquals(1, lookups)

        banned = false
        time += 6.minutes
        assertFalse(isBanned())
        assertEquals(2, lookups)
    }
}
