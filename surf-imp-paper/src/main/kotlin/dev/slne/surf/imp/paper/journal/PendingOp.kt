package dev.slne.surf.imp.paper.journal

import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * A call to the microservice that moves items, with everything needed to repeat it and to hand out the items
 * afterwards. Item bytes are lists of stacks serialized by `GiftItems.encode`; empty for no items.
 */
@Serializable
sealed interface PendingOp {

    /** A new gift with [items]; they return to the sender unless it is stored. */
    @Serializable
    class Send(
        val senderName: String,
        val recipient: @Contextual UUID,
        val recipientName: String,
        val items: ByteArray,
        val itemCount: Int,
        val anonymous: Boolean,
        val message: String,
    ) : PendingOp {
        /** The item bytes that belong to the sender once the microservice answered [result]. */
        fun settle(result: CreateGiftResult): List<ByteArray> =
            if (result is CreateGiftResult.Success) emptyList() else nonEmpty(items)
    }

    /**
     * New contents of a stored gift.
     *
     * @property content what the gift holds afterwards
     * @property added the part of [content] the player put in from the inventory
     * @property removed stored stacks the player takes out; theirs only once the save succeeded
     */
    @Serializable
    class Save(
        val giftId: ULong,
        val lockToken: @Contextual UUID,
        val recipientName: String,
        val content: ByteArray,
        val itemCount: Int,
        val anonymous: Boolean,
        val message: String,
        val added: ByteArray,
        val removed: ByteArray,
    ) : PendingOp {
        fun settle(result: SaveGiftResult): List<ByteArray> =
            nonEmpty(if (result == SaveGiftResult.Saved) removed else added)
    }

    /**
     * Deleting a stored gift.
     *
     * @property stored the stored stacks; the player's only once the gift is deleted
     * @property added stacks the player had put into the editor
     * @property messageKey the text that confirms the withdrawal
     */
    @Serializable
    class Withdraw(
        val giftId: ULong,
        val lockToken: @Contextual UUID,
        val recipientName: String,
        val stored: ByteArray,
        val added: ByteArray,
        val messageKey: String,
    ) : PendingOp {
        fun settle(result: WithdrawGiftResult): List<ByteArray> =
            if (result == WithdrawGiftResult.Withdrawn) nonEmpty(stored, added) else nonEmpty(added)
    }

    /** Collecting a gift; its package is built once the microservice agreed. */
    @Serializable
    class Collect(val giftId: ULong, val playerName: String, val language: String) : PendingOp

    /** Unwrapping the package [packageItem], which was taken from the player for the duration. */
    @Serializable
    class Unwrap(val giftId: ULong, val playerName: String, val language: String, val packageItem: ByteArray) : PendingOp
}

/** The gift an operation changes, or null for a gift that does not exist yet. */
val PendingOp.giftId: ULong?
    get() = when (this) {
        is PendingOp.Send -> null
        is PendingOp.Save -> giftId
        is PendingOp.Withdraw -> giftId
        is PendingOp.Collect -> giftId
        is PendingOp.Unwrap -> giftId
    }

private fun nonEmpty(vararg items: ByteArray) = items.filter { it.isNotEmpty() }
