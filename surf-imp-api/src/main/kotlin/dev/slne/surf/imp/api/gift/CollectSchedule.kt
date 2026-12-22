package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * From when recipients can collect their gifts, valid for the whole network.
 *
 * @property collectFrom null while no date is set; gifts cannot be collected then
 * @property open whether gifts can be collected now, decided by the microservice's clock
 */
@Serializable
data class CollectSchedule(val collectFrom: @Contextual Instant?, val open: Boolean)
