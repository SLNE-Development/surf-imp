package dev.slne.surf.imp.microservice.logic

import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies when an edit lock blocks others and who may still use it. */
class GiftLockTest {

    private val token = UUID.fromString("c926568e-d50f-4b97-851f-65415c131e3b")
    private val other = UUID.fromString("0f4b3c1e-8f0a-4a57-9d5b-1d2a3e4f5a6b")
    private val now = Instant.parse("2026-12-20T12:00:00Z")

    @Test
    fun `no lock blocks nobody`() {
        assertFalse(GiftLock(null, null).isActive(now))
    }

    @Test
    fun `lock blocks until it runs out`() {
        val lock = GiftLock(token, now.plusSeconds(60))
        assertTrue(lock.isActive(now))
        assertFalse(lock.isActive(now.plusSeconds(60)))
    }

    @Test
    fun `only the token holder may use the lock`() {
        val lock = GiftLock(token, now.plusSeconds(60))
        assertTrue(lock.isHeldBy(token))
        assertFalse(lock.isHeldBy(other))
    }

    @Test
    fun `holder keeps an expired lock until someone takes over`() {
        assertTrue(GiftLock(token, now.minusSeconds(1)).isHeldBy(token))
    }
}
