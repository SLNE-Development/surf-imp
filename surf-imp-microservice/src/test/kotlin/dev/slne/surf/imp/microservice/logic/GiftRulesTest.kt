package dev.slne.surf.imp.microservice.logic

import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.microservice.logic.GiftRules.ContentProblem
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Verifies the gift rules that need no database. */
class GiftRulesTest {

    private val alice = UUID.fromString("c926568e-d50f-4b97-851f-65415c131e3b")
    private val bob = UUID.fromString("0f4b3c1e-8f0a-4a57-9d5b-1d2a3e4f5a6b")
    private val items = byteArrayOf(1, 2, 3)
    private val date = Instant.parse("2026-12-24T17:00:00Z")

    @Test
    fun `valid gift passes`() {
        assertNull(GiftRules.checkCreate(alice, "Alice", bob, "Bob", items))
    }

    @Test
    fun `gift to yourself is refused`() {
        assertEquals(CreateGiftResult.SelfGift, GiftRules.checkCreate(alice, "Alice", alice, "Alice", items))
    }

    @Test
    fun `empty gift is refused`() {
        assertEquals(CreateGiftResult.Empty, GiftRules.checkCreate(alice, "Alice", bob, "Bob", ByteArray(0)))
    }

    @Test
    fun `too large gift is refused`() {
        val large = ByteArray(GiftLimits.MAX_ITEM_BYTES + 1)
        assertEquals(CreateGiftResult.TooLarge, GiftRules.checkCreate(alice, "Alice", bob, "Bob", large))
        assertNull(GiftRules.checkContent(ByteArray(GiftLimits.MAX_ITEM_BYTES)))
        assertEquals(ContentProblem.TOO_LARGE, GiftRules.checkContent(large))
    }

    @Test
    fun `invalid names are refused`() {
        assertEquals(CreateGiftResult.InvalidName, GiftRules.checkCreate(alice, "", bob, "Bob", items))
        assertEquals(CreateGiftResult.InvalidName, GiftRules.checkCreate(alice, "Alice", bob, "B".repeat(17), items))
    }

    @Test
    fun `never open without a date`() {
        assertFalse(GiftRules.isOpen(null, date))
    }

    @Test
    fun `open from the date on`() {
        assertFalse(GiftRules.isOpen(date, date.minusSeconds(1)))
        assertTrue(GiftRules.isOpen(date, date))
        assertTrue(GiftRules.isOpen(date, date.plusSeconds(3600)))
    }

    @Test
    fun `ended from the end date on, never without one`() {
        assertFalse(GiftRules.hasEnded(null, date))
        assertFalse(GiftRules.hasEnded(date, date.minusMillis(1)))
        assertTrue(GiftRules.hasEnded(date, date))
    }

    @Test
    fun `lock lasts the edit lock duration`() {
        assertEquals(date.plusMillis(GiftLimits.EDIT_LOCK_DURATION.inWholeMilliseconds), GiftRules.lockUntil(date))
    }

    @Test
    fun `message is trimmed and capped`() {
        assertEquals("Hallo", GiftRules.normalizeMessage("  Hallo \n"))
        assertEquals("", GiftRules.normalizeMessage("   "))
        assertEquals(GiftLimits.MAX_MESSAGE_LENGTH, GiftRules.normalizeMessage("a".repeat(2000)).length)
    }

    @Test
    fun `only the recipient can unwrap a collected package, once`() {
        val collected = Gift(1u, alice, "Alice", bob, "Bob", 1, false, date, collectedAt = date)
        assertTrue(GiftRules.canUnwrap(collected, bob))
        assertFalse(GiftRules.canUnwrap(collected, alice))
        assertFalse(GiftRules.canUnwrap(Gift(1u, alice, "Alice", bob, "Bob", 1, false, date, null), bob))
        assertFalse(GiftRules.canUnwrap(Gift(1u, alice, "Alice", bob, "Bob", 1, false, date, date, openedAt = date), bob))
    }

    @Test
    fun `received gift hides an anonymous sender`() {
        fun gift(anonymous: Boolean) = Gift(1u, alice, "Alice", bob, "Bob", 1, anonymous, date, null)
        assertNull(GiftRules.toReceived(gift(anonymous = true)).senderName)
        assertEquals("Alice", GiftRules.toReceived(gift(anonymous = false)).senderName)
    }
}
