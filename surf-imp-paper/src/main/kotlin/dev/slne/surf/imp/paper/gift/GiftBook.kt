package dev.slne.surf.imp.paper.gift

import dev.slne.surf.api.paper.builder.buildLore
import dev.slne.surf.api.paper.builder.displayName
import dev.slne.surf.imp.paper.i18n.translate
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.BookMeta

/**
 * The written book with the sender's message that comes out of a gift package: a title page saying for whom
 * and from whom it is, followed by the message.
 */
object GiftBook {

    /** The book for [message], or null if there is none. A null [senderName] stands for an anonymous sender. */
    fun create(language: String, senderName: String?, recipientName: String, message: String): ItemStack? {
        val pages = BookPages.split(message)
        if (pages.isEmpty()) return null
        val author = senderName?.let { Component.text(it) } ?: translate(language, "imp.book.anonymous-author")

        val book = ItemStack.of(Material.WRITTEN_BOOK)
        book.editMeta(BookMeta::class.java) { meta ->
            meta.title(translate(language, "imp.book.title"))
            meta.author(author)
            meta.addPages(titlePage(language, author, recipientName))
            // Plain text components, so nothing the sender typed is read as formatting.
            meta.addPages(*pages.map { Component.text(it) }.toTypedArray())
        }
        book.displayName { append(translate(language, "imp.book.name")) }
        book.buildLore {
            emptyLine()
            line {
                if (senderName == null) {
                    append(translate(language, "imp.package.from-anonymous"))
                } else {
                    append(translate(language, "imp.package.from", "sender" to senderName))
                }
            }
            line { append(translate(language, "imp.package.to", "recipient" to recipientName)) }
            emptyLine()
            line { append(translate(language, "imp.book.hint")) }
            emptyLine()
        }
        return book
    }

    // Dark colors, because light ones can hardly be read on the paper of a book.
    private fun titlePage(language: String, author: Component, recipientName: String): Component {
        fun text(key: String, color: TextColor) = translate(language, key).color(color)

        return Component.join(
            JoinConfiguration.newlines(),
            Component.empty(),
            text("imp.book.title", NamedTextColor.DARK_RED).decorate(TextDecoration.BOLD),
            Component.text("✦ ✦ ✦", NamedTextColor.GOLD),
            Component.empty(),
            text("imp.book.to", NamedTextColor.DARK_GRAY),
            Component.text(recipientName, NamedTextColor.DARK_GREEN),
            Component.empty(),
            text("imp.book.from", NamedTextColor.DARK_GRAY),
            author.color(NamedTextColor.DARK_GREEN),
            Component.empty(),
            text("imp.book.greeting", NamedTextColor.DARK_RED),
        )
    }
}
