package dev.slne.surf.imp.paper.gui

import kotlin.test.Test
import kotlin.test.assertEquals

/** Verifies which slots of the gift editor take items and which form the frame. */
class EditorLayoutTest {

    @Test
    fun `items go into the seven inner columns of the upper five rows`() {
        val expected = (0 until 5).flatMap { row -> (1..7).map { row * 9 + it } }

        assertEquals(expected, EditorLayout.contentSlots)
    }

    @Test
    fun `the side columns and the button row are locked`() {
        val sides = (0 until 5).flatMap { listOf(it * 9, it * 9 + 8) }

        assertEquals((sides + (45..53)).toSet(), EditorLayout.lockedSlots)
    }

    @Test
    fun `items beyond the content fields are split off`() {
        val (shown, overflow) = EditorLayout.split((1..45).toList())

        assertEquals((1..35).toList(), shown)
        assertEquals((36..45).toList(), overflow)
    }
}
