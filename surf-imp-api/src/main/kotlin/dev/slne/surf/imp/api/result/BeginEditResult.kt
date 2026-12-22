package dev.slne.surf.imp.api.result

import dev.slne.surf.imp.api.gift.Gift
import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.util.UUID

/** Outcome of locking a gift for editing. */
@Serializable
sealed interface BeginEditResult {
    /**
     * The gift is locked for the caller until it is saved, withdrawn or the lock runs out.
     *
     * @property items serialized with `ItemStack.serializeItemsAsBytes`
     * @property lockToken proves the lock in every later call; refresh it while the editor is open
     */
    @Serializable
    class Success(val gift: Gift, val items: ByteArray, val lockToken: @Contextual UUID) : BeginEditResult

    /** The gift does not exist or belongs to someone else. */
    @Serializable
    data object NotFound : BeginEditResult

    /** The recipient collected the gift already; it can no longer be changed. */
    @Serializable
    data object AlreadyCollected : BeginEditResult

    /** The gift is being edited or collected right now. */
    @Serializable
    data object Busy : BeginEditResult
}
