package dev.slne.surf.imp.paper.gui

import dev.slne.surf.api.paper.builder.buildItem
import dev.slne.surf.api.paper.builder.buildLore
import dev.slne.surf.api.paper.builder.displayName
import dev.slne.surf.api.paper.inventory.framework.view.icon.ViewIconColor
import dev.slne.surf.api.paper.inventory.framework.view.icon.ViewIconType
import dev.slne.surf.api.paper.inventory.framework.view.icon.viewIcon
import dev.slne.surf.imp.paper.i18n.translate
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.util.UUID

// Buttons of the gift editor in the surf menu style, in the viewer's language. The icons need the surf
// resource pack.

private const val KEY = "imp.gui.editor"

private fun icon(type: ViewIconType, color: ViewIconColor, language: String, name: String, vararg lines: String): ItemStack =
    viewIcon(type, color) {
        displayName { append(translate(language, "$KEY.$name.name")) }
        buildLore {
            emptyLine()
            lines.forEach { line { append(translate(language, "$KEY.$name.$it")) } }
            emptyLine()
        }
    }

fun backIcon(language: String) = icon(ViewIconType.ARROW_LEFT, ViewIconColor.WHITE, language, "back", "description")

fun cancelIcon(language: String) = icon(ViewIconType.CROSS, ViewIconColor.RED, language, "cancel", "description")

fun sendIcon(language: String, confirm: Boolean) =
    if (confirm) {
        icon(ViewIconType.CHECK, ViewIconColor.GREEN, language, "send-confirm", "description")
    } else {
        icon(ViewIconType.ARROW_RIGHT, ViewIconColor.GREEN, language, "send", "description")
    }

fun saveIcon(language: String) = icon(ViewIconType.CHECK, ViewIconColor.GREEN, language, "save", "description")

fun withdrawIcon(language: String, confirm: Boolean) =
    if (confirm) {
        icon(ViewIconType.EXCLAMATION_MARK, ViewIconColor.RED, language, "withdraw-confirm", "description")
    } else {
        icon(ViewIconType.MINUS, ViewIconColor.RED, language, "withdraw", "description-1", "description-2")
    }

fun anonymousIcon(language: String, anonymous: Boolean): ItemStack =
    viewIcon(ViewIconType.QUESTION_MARK, if (anonymous) ViewIconColor.GREEN else ViewIconColor.WHITE) {
        displayName { append(translate(language, "$KEY.anonymous.name")) }
        buildLore {
            emptyLine()
            line { append(translate(language, if (anonymous) "$KEY.anonymous.on" else "$KEY.anonymous.off")) }
            line { append(translate(language, "$KEY.anonymous.description")) }
            emptyLine()
        }
    }

/** The recipient's head with how the editor works; a plain head without a name while [secret]. */
fun recipientIcon(language: String, recipient: UUID, recipientName: String, edit: Boolean, secret: Boolean): ItemStack = buildItem(Material.PLAYER_HEAD) {
    if (secret) {
        displayName { append(translate(language, "$KEY.recipient.name-random")) }
    } else {
        editMeta(SkullMeta::class.java) { it.owningPlayer = Bukkit.getOfflinePlayer(recipient) }
        displayName { append(translate(language, "$KEY.recipient.name", "recipient" to recipientName)) }
    }
    buildLore {
        emptyLine()
        line { append(translate(language, "$KEY.recipient.description-1")) }
        line { append(translate(language, "$KEY.recipient.description-2")) }
        if (edit) line { append(translate(language, "$KEY.recipient.description-stored")) }
        emptyLine()
    }
}

/** A stored stack that is taken out with the next save. */
fun markedForRemoval(language: String, item: ItemStack): ItemStack = item.clone().apply {
    val lore = lore().orEmpty()
    lore(lore + translate(language, "$KEY.marked"))
}
