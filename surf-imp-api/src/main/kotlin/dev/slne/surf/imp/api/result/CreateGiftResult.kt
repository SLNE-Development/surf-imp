package dev.slne.surf.imp.api.result

import kotlinx.serialization.Serializable

/** Outcome of creating a gift. On anything but [Success] nothing was stored. */
@Serializable
sealed interface CreateGiftResult {
    @Serializable
    data class Success(val giftId: ULong) : CreateGiftResult

    /** The sender already gave this recipient a gift; each pair has at most one. */
    @Serializable
    data object AlreadyGifted : CreateGiftResult

    /** Sender and recipient are the same player. */
    @Serializable
    data object SelfGift : CreateGiftResult

    /** A gift needs at least one item. */
    @Serializable
    data object Empty : CreateGiftResult

    /** The items exceed [dev.slne.surf.imp.api.gift.GiftLimits.MAX_ITEM_BYTES]. */
    @Serializable
    data object TooLarge : CreateGiftResult

    /** A name is empty or longer than a Minecraft name. */
    @Serializable
    data object InvalidName : CreateGiftResult

    /** The end date has passed; no new gifts are accepted. */
    @Serializable
    data object Ended : CreateGiftResult
}
