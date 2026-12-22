package dev.slne.surf.imp.microservice.logic

import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftLimits
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.CreateGiftResult
import java.time.Instant
import java.util.UUID

/** Checks of the gift rules that need no database. */
object GiftRules {

    /** What is wrong with gift contents, if anything. */
    enum class ContentProblem { EMPTY, TOO_LARGE }

    fun checkContent(items: ByteArray): ContentProblem? = when {
        items.isEmpty() -> ContentProblem.EMPTY
        items.size > GiftLimits.MAX_ITEM_BYTES -> ContentProblem.TOO_LARGE
        else -> null
    }

    /** The reason a new gift is refused, or null if it may be stored (apart from the one-per-pair rule). */
    fun checkCreate(sender: UUID, senderName: String, recipient: UUID, recipientName: String, items: ByteArray): CreateGiftResult? {
        if (!isValidName(senderName) || !isValidName(recipientName)) return CreateGiftResult.InvalidName
        if (sender == recipient) return CreateGiftResult.SelfGift
        return when (checkContent(items)) {
            ContentProblem.EMPTY -> CreateGiftResult.Empty
            ContentProblem.TOO_LARGE -> CreateGiftResult.TooLarge
            null -> null
        }
    }

    private fun isValidName(name: String) = name.isNotBlank() && name.length <= GiftLimits.MAX_NAME_LENGTH

    /** Gifts can be collected from [collectFrom] on; never while no date is set. */
    fun isOpen(collectFrom: Instant?, now: Instant): Boolean = collectFrom != null && !now.isBefore(collectFrom)

    /** No gifts can be created from [createUntil] on; there is no end while no date is set. */
    fun hasEnded(createUntil: Instant?, now: Instant): Boolean = createUntil != null && !now.isBefore(createUntil)

    /** Until when a lock taken or refreshed at [now] lasts. */
    fun lockUntil(now: Instant): Instant = now.plusMillis(GiftLimits.EDIT_LOCK_DURATION.inWholeMilliseconds)

    /** A message as it is stored: trimmed and no longer than allowed. */
    fun normalizeMessage(message: String): String = message.trim().take(GiftLimits.MAX_MESSAGE_LENGTH)

    /** Whether [player] can unwrap the package of [gift]: collected by them and not unwrapped yet. */
    fun canUnwrap(gift: Gift, player: UUID): Boolean =
        gift.recipient == player && gift.collected && gift.openedAt == null

    /** The gift as its recipient sees it: an anonymous sender stays hidden. */
    fun toReceived(gift: Gift) = ReceivedGift(
        id = gift.id,
        senderName = gift.senderName.takeUnless { gift.anonymous },
    )
}
