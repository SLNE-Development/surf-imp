package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Serializable

/**
 * Everything the imp NPC's main menu shows a player.
 *
 * @property sent every gift the player created, open and collected
 * @property received the gifts the player can collect; always empty while [schedule] is not open
 */
@Serializable
data class GiftOverview(val sent: List<Gift>, val received: List<ReceivedGift>, val schedule: CollectSchedule)
