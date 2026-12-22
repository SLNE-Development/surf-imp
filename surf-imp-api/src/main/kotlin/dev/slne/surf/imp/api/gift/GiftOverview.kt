package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Serializable

/**
 * Everything the imp NPC's main menu shows a player.
 *
 * @property sentCount number of gifts the player created, open and collected
 * @property receivedCount number of gifts the player can collect; always 0 while [schedule] is not open
 */
@Serializable
data class GiftOverview(val sentCount: Int, val receivedCount: Int, val schedule: CollectSchedule)
