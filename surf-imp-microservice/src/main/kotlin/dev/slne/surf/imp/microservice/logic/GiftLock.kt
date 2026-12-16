package dev.slne.surf.imp.microservice.logic

import java.time.Instant
import java.util.UUID

/**
 * The edit lock of a gift.
 *
 * @property token the token of the last editor; kept after the lock ran out until another editor takes over
 * @property until until when the lock blocks collecting and other editors
 */
data class GiftLock(val token: UUID?, val until: Instant?) {

    /** Whether the lock blocks others at [now]. */
    fun isActive(now: Instant): Boolean = token != null && until != null && now.isBefore(until)

    /**
     * Whether [token] may save or withdraw. Also after the lock ran out, as long as nobody else took it over:
     * collecting clears the token, so a collected gift is never changed.
     */
    fun isHeldBy(token: UUID): Boolean = this.token == token
}
