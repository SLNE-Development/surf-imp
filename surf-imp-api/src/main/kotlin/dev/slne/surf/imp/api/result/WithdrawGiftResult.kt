package dev.slne.surf.imp.api.result

import dev.slne.surf.imp.api.gift.Gift
import kotlinx.serialization.Serializable

/** Outcome of withdrawing a locked gift. */
@Serializable
sealed interface WithdrawGiftResult {
    /** The gift was deleted; [gift] is its last state. */
    @Serializable
    data class Withdrawn(val gift: Gift) : WithdrawGiftResult

    /** The lock token is not (or no longer) the gift's lock, or the gift is gone; nothing was deleted. */
    @Serializable
    data object LockLost : WithdrawGiftResult
}
