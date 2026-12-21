package dev.slne.surf.imp.paper.gift

/**
 * Splits a message over the pages of a written book. A page shows a limited number of lines and cuts off the
 * rest, so lines are wrapped here; the limits are conservative, because the game font is not monospaced.
 */
object BookPages {

    const val CHARS_PER_LINE = 18
    const val LINES_PER_PAGE = 13

    fun split(message: String): List<String> {
        if (message.isBlank()) return emptyList()
        return message.trim().lines().flatMap(::wrap).chunked(LINES_PER_PAGE).map { it.joinToString("\n") }
    }

    /** Cuts a word into pieces of at most a line, never through a character made of two UTF-16 units. */
    private fun cut(word: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        while (start < word.length) {
            var end = minOf(start + CHARS_PER_LINE, word.length)
            if (end < word.length && word[end - 1].isHighSurrogate()) end--
            parts += word.substring(start, end)
            start = end
        }
        return parts
    }

    /** Wraps one line at spaces; only a word longer than a line is cut apart. */
    private fun wrap(line: String): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in line.split(' ').filter { it.isNotEmpty() }) {
            for (part in cut(word)) {
                current = when {
                    current.isEmpty() -> part
                    current.length + 1 + part.length <= CHARS_PER_LINE -> "$current $part"
                    else -> part.also { lines += current }
                }
            }
        }
        lines += current
        return lines
    }
}
