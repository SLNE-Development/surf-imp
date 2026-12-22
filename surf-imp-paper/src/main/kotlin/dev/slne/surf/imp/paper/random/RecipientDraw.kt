package dev.slne.surf.imp.paper.random

import dev.slne.surf.imp.api.gift.GiftLimits
import java.util.UUID
import kotlin.random.Random

/** The rules for drawing a random recipient; knows nothing about the plugins the data comes from. */
object RecipientDraw {

    /** The players of [playtime] (seconds per player) who played at least [minSeconds], and at all. */
    fun eligible(playtime: Map<UUID, Long>, minSeconds: Long): Set<UUID> =
        playtime.filterValues { it > 0 && it >= minSeconds }.keys

    /**
     * Draws one of [candidates], each with the same chance. Players in [excluded], banned players and players
     * without a usable name are skipped. [isBanned] and [nameOf] are only asked for players that were drawn.
     *
     * @return null if nobody is left
     */
    suspend fun draw(
        candidates: Set<UUID>,
        excluded: Set<UUID>,
        random: Random,
        isBanned: suspend (UUID) -> Boolean,
        nameOf: suspend (UUID) -> String?,
    ): Recipient? {
        for (id in (candidates - excluded).shuffled(random)) {
            if (isBanned(id)) continue
            val name = nameOf(id)
            if (name.isNullOrBlank() || name.length > GiftLimits.MAX_NAME_LENGTH) continue
            return Recipient(id, name)
        }
        return null
    }

    data class Recipient(val id: UUID, val name: String)
}
