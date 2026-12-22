package dev.slne.surf.imp.api.result

import kotlinx.serialization.Serializable

/** Outcome of saving an edited gift. On anything but [Saved] the stored gift is unchanged. */
@Serializable
sealed interface SaveGiftResult {
    /** The gift was saved and its lock released. */
    @Serializable
    data object Saved : SaveGiftResult

    /** The lock token is not (or no longer) the gift's lock, or the gift is gone. */
    @Serializable
    data object LockLost : SaveGiftResult

    /** A gift needs at least one item; withdraw it instead. */
    @Serializable
    data object Empty : SaveGiftResult

    /** The items exceed [dev.slne.surf.imp.api.gift.GiftLimits.MAX_ITEM_BYTES]; the lock is kept. */
    @Serializable
    data object TooLarge : SaveGiftResult

    /** The end date has passed, so gifts can no longer be changed; the lock was released. */
    @Serializable
    data object Ended : SaveGiftResult
}
