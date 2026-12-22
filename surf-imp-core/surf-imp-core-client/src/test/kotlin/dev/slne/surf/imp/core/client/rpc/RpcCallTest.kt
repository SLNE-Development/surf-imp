package dev.slne.surf.imp.core.client.rpc

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.milliseconds

/** Verifies that [rpcCall] turns failures into [RpcOutcome.Unavailable] without hiding cancellation. */
class RpcCallTest {

    @Test
    fun `success gives Ok with the value`() = runBlocking {
        val outcome = rpcCall { 42 }
        assertEquals(RpcOutcome.Ok(42), outcome)
    }

    @Test
    fun `an exception gives Unavailable with the cause`() = runBlocking {
        val failure = IllegalStateException("broker down")
        val outcome = rpcCall<Int> { throw failure }
        assertIs<RpcOutcome.Unavailable>(outcome)
        assertSame(failure, outcome.cause)
    }

    @Test
    fun `a timeout gives Unavailable`() = runBlocking {
        val outcome = rpcCall<Int> { throw TimeoutException("no answer") }
        assertIs<RpcOutcome.Unavailable>(outcome)
        Unit // JUnit only runs test methods that return Unit
    }

    @Test
    fun `an error that is no Exception gives Unavailable`() = runBlocking {
        val failure = Throwable("rebuilt from the microservice")
        assertSame(failure, assertIs<RpcOutcome.Unavailable>(rpcCall<Int> { throw failure }).cause)
    }

    @Test
    fun `an error of the virtual machine is rethrown`() {
        assertFailsWith<OutOfMemoryError> { runBlocking { rpcCall<Int> { throw OutOfMemoryError() } } }
    }

    @Test
    fun `cancellation of the caller is rethrown`() {
        assertFailsWith<TimeoutCancellationException> {
            runBlocking { withTimeout(10.milliseconds) { rpcCall<Int> { awaitCancellation() } } }
        }
    }

    @Test
    fun `cancellation inside the microservice gives Unavailable`() = runBlocking {
        assertIs<RpcOutcome.Unavailable>(rpcCall<Int> { throw CancellationException("stopping") })
        Unit
    }
}
