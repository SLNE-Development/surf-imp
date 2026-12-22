package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Serializable

/** Numbers for staff: how many gifts are open and collected, and the collect date. */
@Serializable
data class GiftStats(val open: Long, val collected: Long, val schedule: CollectSchedule)
