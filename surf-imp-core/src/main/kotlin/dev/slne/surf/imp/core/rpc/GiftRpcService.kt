package dev.slne.surf.imp.core.rpc

import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftOverview
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import dev.slne.surf.rabbitmq.api.rpc.RpcService
import java.util.UUID

/**
 * Creating, editing and collecting Secret Santa gifts. Items are opaque bytes to the microservice; only the
 * plugin (de)serializes them.
 *
 * A gift that is being edited is locked with a token ([beginEdit]); while locked it cannot be collected, so
 * items can neither be duplicated nor lost. Saving or withdrawing releases the lock.
 *
 * Calls that move items take an `operationId` chosen by the caller. The outcome is stored with it, so a caller
 * that did not get the reply repeats the call with the same id and gets the first answer again, without the
 * change being applied twice.
 */
@RpcService
interface GiftRpcService {

    /** Everything the main menu shows [player]: sent gifts, collectable gifts and the collect date. */
    suspend fun overview(player: UUID): GiftOverview

    /** Every gift [sender] created, open and collected. */
    suspend fun findSent(sender: UUID): List<Gift>

    /** The open gifts of [recipient]; empty while gifts cannot be collected yet. */
    suspend fun findCollectable(recipient: UUID): List<ReceivedGift>

    /** Whether [sender] already gave [recipient] a gift, open or collected. */
    suspend fun hasGifted(sender: UUID, recipient: UUID): Boolean

    /** How many gifts each player was given, open and collected; players without a gift are missing. */
    suspend fun receivedCounts(): Map<UUID, Int>

    /**
     * Stores a new open gift.
     *
     * @param items serialized with `ItemStack.serializeItemsAsBytes`
     * @return [CreateGiftResult.AlreadyGifted] if [sender] already gave [recipient] a gift,
     * [CreateGiftResult.Ended] from the end date on
     */
    suspend fun create(
        operationId: UUID,
        sender: UUID,
        senderName: String,
        recipient: UUID,
        recipientName: String,
        items: ByteArray,
        itemCount: Int,
        anonymous: Boolean,
        message: String,
    ): CreateGiftResult

    /**
     * Locks an open gift of [sender] for editing.
     *
     * @return [BeginEditResult.Busy] if it is locked already, [BeginEditResult.AlreadyCollected] if it was
     * collected
     */
    suspend fun beginEdit(giftId: ULong, sender: UUID): BeginEditResult

    /**
     * Extends the lock [lockToken] of [giftId]; false if it is no longer the gift's lock. From the end date on
     * the lock is released instead, also with false.
     */
    suspend fun refreshEdit(giftId: ULong, lockToken: UUID): Boolean

    /**
     * Saves the contents of a locked gift and releases the lock. From the end date on the lock is released
     * without saving ([SaveGiftResult.Ended]).
     */
    suspend fun saveEdit(
        operationId: UUID,
        giftId: ULong,
        lockToken: UUID,
        items: ByteArray,
        itemCount: Int,
        anonymous: Boolean,
        message: String,
    ): SaveGiftResult

    /** Deletes a locked gift; the plugin gives the items in the editor back. */
    suspend fun withdraw(operationId: UUID, giftId: ULong, lockToken: UUID): WithdrawGiftResult

    /**
     * Marks an open gift of [recipient] as collected, so its package can be handed out. A gift is collected at most once.
     *
     * @return [CollectGiftResult.NotOpen] before the collect date, [CollectGiftResult.Busy] while the sender
     * edits it
     */
    suspend fun collect(operationId: UUID, giftId: ULong, recipient: UUID): CollectGiftResult

    /** The contents of a collected, not yet unwrapped package of [recipient], without unwrapping it. */
    suspend fun findPackage(giftId: ULong, recipient: UUID): OpenGiftResult

    /** Unwraps the package of [recipient] and returns its contents. A package is unwrapped at most once. */
    suspend fun openPackage(operationId: UUID, giftId: ULong, recipient: UUID): OpenGiftResult
}
