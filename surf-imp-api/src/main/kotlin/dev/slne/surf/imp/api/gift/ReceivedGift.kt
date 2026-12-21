package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Serializable

/**
 * An open gift as its recipient sees it. The sender stays hidden for an anonymous gift: [senderName] is null
 * then, and the sender's id is never part of it.
 */
@Serializable
data class ReceivedGift(
    val id: ULong,
    val senderName: String?,
) {
    val anonymous get() = senderName == null
}
