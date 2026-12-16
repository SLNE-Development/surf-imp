package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Serializable

/**
 * An open gift as its recipient sees it. The sender stays hidden for an anonymous gift: [senderName] is null
 * then, and the sender's id is never part of it.
 */
@Serializable
class ReceivedGift(
    val id: ULong,
    val senderName: String?,
    /** The items, serialized with `ItemStack.serializeItemsAsBytes`; needed to check the inventory space. */
    val items: ByteArray,
) {
    val anonymous get() = senderName == null

    override fun equals(other: Any?) = other is ReceivedGift && other.id == id
    override fun hashCode() = id.hashCode()
}
