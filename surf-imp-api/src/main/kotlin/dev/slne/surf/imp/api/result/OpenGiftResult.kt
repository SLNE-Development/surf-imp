package dev.slne.surf.imp.api.result

import kotlinx.serialization.Serializable

/** Outcome of looking into or unwrapping a gift package. */
@Serializable
sealed interface OpenGiftResult {
    /**
     * The contents of the package.
     *
     * @property senderName null for an anonymous gift
     * @property message empty if the sender wrote none
     */
    @Serializable
    class Success(val items: ByteArray, val senderName: String?, val message: String) : OpenGiftResult

    /** There is no such package for this player, or it was unwrapped already. */
    @Serializable
    data object NotFound : OpenGiftResult
}
