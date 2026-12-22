package dev.slne.surf.imp.core.client.rpc

import dev.slne.surf.api.core.util.logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Result of an RPC call that may fail because the microservice is unreachable. */
sealed interface RpcOutcome<out T> {

    /** The microservice answered with [value]. */
    data class Ok<T>(val value: T) : RpcOutcome<T>

    /** The call failed, e.g. timeout or broken connection; [cause] is already logged. */
    data class Unavailable(val cause: Throwable) : RpcOutcome<Nothing>
}

private val log = logger()

/**
 * Runs an RPC call and never throws for a failed call: every failure becomes
 * [RpcOutcome.Unavailable] and is logged. If the calling coroutine was cancelled, the
 * [CancellationException] is rethrown; one that only came from the microservice is a failed call.
 */
suspend fun <T> rpcCall(block: suspend () -> T): RpcOutcome<T> = try {
    RpcOutcome.Ok(block())
} catch (e: VirtualMachineError) {
    throw e
} catch (e: Throwable) {
    // Not only Exception: surf-rabbitmq reports errors it cannot rebuild as a plain Throwable.
    if (e is CancellationException) currentCoroutineContext().ensureActive()
    log.atWarning()
        .withCause(e)
        .log("Imp microservice call failed")
    RpcOutcome.Unavailable(e)
}
