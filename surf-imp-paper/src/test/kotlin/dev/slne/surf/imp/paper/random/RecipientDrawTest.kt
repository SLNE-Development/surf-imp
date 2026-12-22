package dev.slne.surf.imp.paper.random

import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RecipientDrawTest {

    private val alice = UUID(0, 1)
    private val bob = UUID(0, 2)
    private val carol = UUID(0, 3)
    private val names = mapOf(alice to "Alice", bob to "Bob", carol to "Carol")

    private fun draw(
        candidates: Set<UUID> = names.keys,
        excluded: Set<UUID> = emptySet(),
        banned: Set<UUID> = emptySet(),
        random: Random = Random(1),
        received: Map<UUID, Int> = emptyMap(),
        nameOf: (UUID) -> String? = names::get,
    ) = runBlocking { RecipientDraw.draw(candidates, excluded, received, random, { it in banned }, { nameOf(it) }) }

    @Test
    fun `only players with enough playtime are eligible`() {
        val playtime = mapOf(alice to 10_799L, bob to 10_800L, carol to 50_000L)
        assertEquals(setOf(bob, carol), RecipientDraw.eligible(playtime, 10_800))
    }

    @Test
    fun `without a minimum a player still has to have played`() {
        assertEquals(setOf(bob), RecipientDraw.eligible(mapOf(alice to 0L, bob to 1L), 0))
    }

    @Test
    fun `excluded and banned players are never drawn`() {
        repeat(50) { seed ->
            assertEquals(carol, draw(excluded = setOf(alice), banned = setOf(bob), random = Random(seed))?.id)
        }
    }

    @Test
    fun `every candidate can be drawn`() {
        assertEquals(names.keys, (0 until 100).mapNotNull { draw(random = Random(it))?.id }.toSet())
    }

    @Test
    fun `only the players with the fewest gifts are drawn`() {
        val drawn = (0 until 100).mapNotNull { draw(received = mapOf(alice to 10), random = Random(it))?.id }
        assertEquals(setOf(bob, carol), drawn.toSet())
    }

    @Test
    fun `the next level is drawn if nobody with fewer gifts is left`() {
        val received = mapOf(bob to 1, carol to 2)
        repeat(50) { seed ->
            assertEquals(bob, draw(excluded = setOf(alice), received = received, random = Random(seed))?.id)
            assertEquals(bob, draw(banned = setOf(alice), received = received, random = Random(seed))?.id)
        }
    }

    @Test
    fun `every gift underway counts on top of the stored ones`() {
        val counts = RecipientDraw.countGifts(mapOf(alice to 2, carol to 1), listOf(alice, bob, bob))
        assertEquals(mapOf(alice to 3, bob to 2, carol to 1), counts)
    }

    @Test
    fun `gifts are spread evenly`() {
        val received = mutableMapOf<UUID, Int>()
        repeat(30) { seed -> received.merge(draw(received = received, random = Random(seed))!!.id, 1, Int::plus) }
        assertEquals(names.keys.associateWith { 10 }, received.toMap())
    }

    @Test
    fun `nobody left`() {
        assertNull(draw(candidates = emptySet()))
        assertNull(draw(excluded = names.keys))
        assertNull(draw(banned = names.keys))
    }

    @Test
    fun `players without a usable name are skipped`() {
        repeat(20) { seed ->
            val drawn = draw(random = Random(seed)) { if (it == bob) "Bob" else if (it == alice) null else "x".repeat(17) }
            assertEquals(RecipientDraw.Recipient(bob, "Bob"), drawn)
        }
    }

    @Test
    fun `a failing ban lookup draws nobody`() {
        assertFailsWith<IllegalStateException> {
            runBlocking { RecipientDraw.draw(names.keys, emptySet(), emptyMap(), Random(1), { error("down") }, names::get) }
        }
    }
}
