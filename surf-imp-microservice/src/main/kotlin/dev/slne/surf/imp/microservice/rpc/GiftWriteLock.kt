package dev.slne.surf.imp.microservice.rpc

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes every gift write, so a check and the write that follows it cannot interleave with another write:
 * a gift cannot be collected while an editor takes its lock, and the one-gift-per-pair rule holds under
 * parallel clicks. Valid because only one microservice instance runs.
 */
object GiftWriteLock {

    private val mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}
