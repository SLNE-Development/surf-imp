package dev.slne.surf.imp.api.result

import kotlinx.serialization.Serializable

/** Outcome of withdrawing a locked gift. */
@Serializable
sealed interface WithdrawGiftResult {
    /** The gift was deleted. */
    @Serializable
    data object Withdrawn : WithdrawGiftResult

    /** The lock token is not (or no longer) the gift's lock, or the gift is gone; nothing was deleted. */
    @Serializable
    data object LockLost : WithdrawGiftResult
}
