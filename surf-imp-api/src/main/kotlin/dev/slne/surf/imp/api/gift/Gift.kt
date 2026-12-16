package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/**
 * A Secret Santa gift as its sender sees it. Two gifts are equal when they have the same [id], because
 * [items] is a byte array without value equality.
 */
@Serializable
class Gift(
    val id: ULong,
    val sender: @Contextual UUID,
    /** Name of the sender when the gift was created. */
    val senderName: String,
    val recipient: @Contextual UUID,
    val recipientName: String,
    /** The items, serialized with `ItemStack.serializeItemsAsBytes`; opaque outside the Paper plugin. */
    val items: ByteArray,
    /** Whether the recipient does not see who sent the gift. */
    val anonymous: Boolean,
    val createdAt: @Contextual Instant,
    /** When the recipient collected the gift; null while it is open and the sender may still change it. */
    val collectedAt: @Contextual Instant?,
) {
    val collected get() = collectedAt != null

    override fun equals(other: Any?) = other is Gift && other.id == id
    override fun hashCode() = id.hashCode()
}
