package dev.slne.surf.imp.api.result

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.util.UUID

/** Outcome of collecting a gift. */
@Serializable
sealed interface CollectGiftResult {
    /**
     * The gift is marked collected; hand out [items].
     *
     * @property senderName null for an anonymous gift
     * @property sender only for telling the sender, never to be shown to the recipient
     */
    @Serializable
    class Success(
        val items: ByteArray,
        val senderName: String?,
        val sender: @Contextual UUID,
        val recipientName: String,
    ) : CollectGiftResult

    /** The collect date has not been reached or is not set. */
    @Serializable
    data object NotOpen : CollectGiftResult

    /** The gift does not exist, is not for this player or was collected already. */
    @Serializable
    data object NotFound : CollectGiftResult

    /** The sender is editing the gift right now. */
    @Serializable
    data object Busy : CollectGiftResult
}
