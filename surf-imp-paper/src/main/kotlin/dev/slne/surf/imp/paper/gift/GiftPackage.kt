package dev.slne.surf.imp.paper.gift

import com.nexomc.nexo.api.NexoItems
import dev.slne.surf.api.paper.builder.buildLore
import dev.slne.surf.api.paper.builder.displayName
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.i18n.translate
import dev.slne.surf.imp.paper.plugin
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.UUID

/**
 * The gift package: the Nexo item of the config, bound to one gift and its recipient. It holds no contents,
 * those stay in the microservice until it is unwrapped, so a copy of a package is worthless.
 */
object GiftPackage {

    private val giftKey get() = NamespacedKey(plugin, "gift_id")
    private val recipientKey get() = NamespacedKey(plugin, "recipient")

    /** What a package says about itself. */
    data class Binding(val giftId: ULong, val recipient: UUID)

    /**
     * A package for gift [giftId], or null if Nexo does not know the configured item. A null [senderName]
     * stands for an anonymous sender.
     */
    fun create(
        language: String,
        giftId: ULong,
        recipient: UUID,
        recipientName: String,
        senderName: String?,
    ): ItemStack? {
        val item = NexoItems.itemFromId(ImpConfig.getConfig().packageItemId)?.build() ?: return null
        item.amount = 1
        // Replaces the name and lore the Nexo item brings along.
        item.displayName { append(translate(language, "imp.package.name")) }
        item.buildLore {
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
            line { append(translate(language, "imp.package.hint")) }
            emptyLine()
        }
        item.editMeta { meta ->
            meta.setMaxStackSize(1)
            meta.persistentDataContainer.set(giftKey, PersistentDataType.LONG, giftId.toLong())
            meta.persistentDataContainer.set(recipientKey, PersistentDataType.STRING, recipient.toString())
        }
        return item
    }

    /** The binding of [item], or null if it is no gift package. */
    fun read(item: ItemStack?): Binding? {
        if (item == null || item.isEmpty) return null
        val data = item.itemMeta?.persistentDataContainer ?: return null
        val giftId = data.get(giftKey, PersistentDataType.LONG) ?: return null
        val recipient = data.get(recipientKey, PersistentDataType.STRING) ?: return null
        return Binding(giftId.toULong(), UUID.fromString(recipient))
    }
}
