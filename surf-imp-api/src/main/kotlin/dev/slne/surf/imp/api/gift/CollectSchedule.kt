package dev.slne.surf.imp.api.gift

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * From when recipients can collect their gifts and until when gifts can be created, valid for the whole network.
 *
 * @property collectFrom null while no date is set; gifts cannot be collected then
 * @property open whether gifts can be collected now, decided by the microservice's clock
 * @property createUntil from then on gifts can neither be created nor changed; null for no end
 * @property ended whether [createUntil] has passed, decided by the microservice's clock. Gifts can still be
 * collected and taken back by their senders
 */
@Serializable
data class CollectSchedule(
    val collectFrom: @Contextual Instant?,
    val open: Boolean,
    val createUntil: @Contextual Instant? = null,
    val ended: Boolean = false,
)
