package dev.slne.surf.imp.paper.gift

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Verifies how a message is split over the pages of a book. */
class BookPagesTest {

    @Test
    fun `short message is one page`() {
        assertEquals(listOf("Frohe Weihnachten!"), BookPages.split("Frohe Weihnachten!"))
    }

    @Test
    fun `blank message has no pages`() {
        assertEquals(emptyList(), BookPages.split("  "))
    }

    @Test
    fun `words are not cut apart`() {
        val text = List(100) { "Geschenk" }.joinToString(" ")
        val pages = BookPages.split(text)
        assertTrue(pages.size > 1)
        assertEquals(text, pages.joinToString(" ") { it.replace('\n', ' ') })
    }

    @Test
    fun `every page fits the book`() {
        val pages = BookPages.split("a\n".repeat(40) + "b".repeat(400))
        pages.forEach { page ->
            val lines = page.split('\n')
            assertTrue(lines.size <= BookPages.LINES_PER_PAGE)
            assertTrue(lines.all { it.length <= BookPages.CHARS_PER_LINE })
        }
    }

    @Test
    fun `a character of two code units stays whole`() {
        val word = "a".repeat(BookPages.CHARS_PER_LINE - 1) + "\uD83C\uDF81"

        val lines = BookPages.split(word).single().split("\n")

        assertEquals(listOf("a".repeat(BookPages.CHARS_PER_LINE - 1), "\uD83C\uDF81"), lines)
    }
}
