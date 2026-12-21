package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/** A Secret Santa gift as its sender sees it, without its items: lists and menus only need their number. */
@Serializable
data class Gift(
    val id: ULong,
    val sender: @Contextual UUID,
    /** Name of the sender when the gift was created. */
    val senderName: String,
    val recipient: @Contextual UUID,
    val recipientName: String,
    /** Number of item stacks in the gift. */
    val itemCount: Int,
    /** Whether the recipient does not see who sent the gift. */
    val anonymous: Boolean,
    val createdAt: @Contextual Instant,
    /** When the recipient collected the gift package; null while it is open and the sender may still change it. */
    val collectedAt: @Contextual Instant?,
    /** The sender's message, handed to the recipient as a book; empty for none. */
    val message: String = "",
    /** When the recipient unwrapped the collected package; null before that. */
    val openedAt: @Contextual Instant? = null,
) {
    val collected get() = collectedAt != null
}
