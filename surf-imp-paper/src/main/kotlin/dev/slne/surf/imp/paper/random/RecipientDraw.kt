package dev.slne.surf.imp.paper.random

import dev.slne.surf.imp.api.gift.GiftLimits
import java.util.UUID
import kotlin.random.Random

/** The rules for drawing a random recipient; knows nothing about the plugins the data comes from. */
object RecipientDraw {

    /** The players of [playtime] (seconds per player) who played at least [minSeconds], and at all. */
    fun eligible(playtime: Map<UUID, Long>, minSeconds: Long): Set<UUID> =
        playtime.filterValues { it > 0 && it >= minSeconds }.keys

    /** The gifts per player: those [stored] plus one for each entry of [underway], which may name a player repeatedly. */
    fun countGifts(stored: Map<UUID, Int>, underway: List<UUID>): Map<UUID, Int> =
        stored.toMutableMap().apply { underway.forEach { merge(it, 1, Int::plus) } }

    /**
     * Draws one of the [candidates] with the fewest gifts in [received], each with the same chance. Players in
     * [excluded], banned players and players without a usable name are skipped; if that leaves nobody, those
     * with the next higher number of gifts follow. [isBanned] and [nameOf] are only asked for players that were
     * drawn.
     *
     * @param received gifts per player; a missing player has none
     * @return null if nobody is left
     */
    suspend fun draw(
        candidates: Set<UUID>,
        excluded: Set<UUID>,
        received: Map<UUID, Int>,
        random: Random,
        isBanned: suspend (UUID) -> Boolean,
        nameOf: suspend (UUID) -> String?,
    ): Recipient? {
        // The sort is stable, so players with equally many gifts stay shuffled.
        for (id in (candidates - excluded).shuffled(random).sortedBy { received[it] ?: 0 }) {
            if (isBanned(id)) continue
            val name = nameOf(id)
            if (name.isNullOrBlank() || name.length > GiftLimits.MAX_NAME_LENGTH) continue
            return Recipient(id, name)
        }
        return null
    }

    data class Recipient(val id: UUID, val name: String)
}
