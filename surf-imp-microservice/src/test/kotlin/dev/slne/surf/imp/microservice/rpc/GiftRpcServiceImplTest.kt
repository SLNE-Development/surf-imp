package dev.slne.surf.imp.microservice.rpc

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import dev.slne.surf.imp.microservice.db.table.GiftsTable
import dev.slne.surf.imp.microservice.db.table.OperationsTable
import dev.slne.surf.imp.microservice.db.table.SettingsTable
import dev.slne.surf.imp.microservice.logic.ImpClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.PostgreSQLContainer
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The service against a PostgreSQL container. A lost reply is simulated by repeating a call with the same
 * operation id.
 */
class GiftRpcServiceImplTest {

    private val schedule = ScheduleRpcServiceImpl(ImpClock())
    private val service = GiftRpcServiceImpl(ImpClock(), schedule)
    private val sender = UUID.randomUUID()
    private val recipient = UUID.randomUUID()
    private val items = byteArrayOf(1, 2, 3)
    private val past = Instant.parse("2000-01-01T00:00:00Z")

    @BeforeEach
    fun resetDatabase(): Unit = runBlocking {
        suspendTransaction {
            SchemaUtils.drop(GiftsTable, SettingsTable, OperationsTable)
            SchemaUtils.create(GiftsTable, SettingsTable, OperationsTable)
        }
    }

    private suspend fun create(operation: UUID = UUID.randomUUID()) =
        service.create(operation, sender, "Alice", recipient, "Bob", items, 1, false, "")

    private suspend fun createdId() = assertIs<CreateGiftResult.Success>(create()).giftId

    private suspend fun openCollecting() {
        schedule.setCollectFrom(Instant.parse("2000-01-01T00:00:00Z"))
    }

    @Test
    fun `repeated create returns the first outcome and stores one gift`(): Unit = runBlocking {
        val operation = UUID.randomUUID()
        val first = create(operation)

        assertEquals(first, create(operation))
        assertEquals(1, service.findSent(sender).size)
    }

    @Test
    fun `repeated create of a withdrawn gift does not store it again`(): Unit = runBlocking {
        val operation = UUID.randomUUID()
        val id = assertIs<CreateGiftResult.Success>(create(operation)).giftId
        val lock = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
        service.withdraw(UUID.randomUUID(), id, lock.lockToken)

        create(operation)

        assertEquals(emptyList(), service.findSent(sender))
    }

    @Test
    fun `repeated save and withdraw report success again`(): Unit = runBlocking {
        val id = createdId()
        val lock = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
        val save = UUID.randomUUID()
        repeat(2) {
            assertEquals(SaveGiftResult.Saved, service.saveEdit(save, id, lock.lockToken, byteArrayOf(9), 1, true, ""))
        }

        val again = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
        assertContentEquals(byteArrayOf(9), again.items)
        val withdraw = UUID.randomUUID()
        repeat(2) { assertEquals(WithdrawGiftResult.Withdrawn, service.withdraw(withdraw, id, again.lockToken)) }
    }

    @Test
    fun `repeated collect and unwrap answer as before`(): Unit = runBlocking {
        val id = createdId()
        openCollecting()
        val collect = UUID.randomUUID()
        repeat(2) { assertIs<CollectGiftResult.Success>(service.collect(collect, id, recipient)) }
        assertEquals(CollectGiftResult.NotFound, service.collect(UUID.randomUUID(), id, recipient))

        val open = UUID.randomUUID()
        repeat(2) {
            assertContentEquals(items, assertIs<OpenGiftResult.Success>(service.openPackage(open, id, recipient)).items)
        }
        assertEquals(OpenGiftResult.NotFound, service.openPackage(UUID.randomUUID(), id, recipient))
    }

    @Test
    fun `collect queued behind clearing the date is refused`(): Unit = runBlocking {
        val id = createdId()
        openCollecting()

        val collect = GiftWriteLock.withLock {
            // Both queue on the lock, the admin first.
            launch(start = CoroutineStart.UNDISPATCHED) { schedule.setCollectFrom(null) }
            async(start = CoroutineStart.UNDISPATCHED) { service.collect(UUID.randomUUID(), id, recipient) }
        }

        assertEquals(CollectGiftResult.NotOpen, collect.await())
    }

    @Test
    fun `after the end date nothing new is stored, also when repeated`(): Unit = runBlocking {
        schedule.setCreateUntil(past)
        val operation = UUID.randomUUID()

        repeat(2) { assertEquals(CreateGiftResult.Ended, create(operation)) }

        assertEquals(emptyList(), service.findSent(sender))
    }

    @Test
    fun `until the end date gifts can be created and changed`(): Unit = runBlocking {
        val end = Instant.parse("2026-12-30T00:00:00Z")
        suspend fun at(now: Instant, test: suspend (GiftRpcServiceImpl) -> Unit) {
            val clock = ImpClock(Clock.fixed(now, ZoneOffset.UTC))
            test(GiftRpcServiceImpl(clock, ScheduleRpcServiceImpl(clock)))
        }
        schedule.setCreateUntil(end)

        at(end.minusMillis(1)) { service ->
            val created = service.create(UUID.randomUUID(), sender, "Alice", recipient, "Bob", items, 1, false, "")
            val id = assertIs<CreateGiftResult.Success>(created).giftId
            val lock = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
            val saved = service.saveEdit(UUID.randomUUID(), id, lock.lockToken, byteArrayOf(9), 1, false, "")
            assertEquals(SaveGiftResult.Saved, saved)
        }
        at(end) { service ->
            val other = UUID.randomUUID()
            val created = service.create(UUID.randomUUID(), sender, "Alice", other, "Carol", items, 1, false, "")
            assertEquals(CreateGiftResult.Ended, created)
        }
    }

    @Test
    fun `an open editor does not block collecting beyond the end date`(): Unit = runBlocking {
        val end = Instant.parse("2026-12-30T00:00:00Z")
        fun at(now: Instant): GiftRpcServiceImpl {
            val clock = ImpClock(Clock.fixed(now, ZoneOffset.UTC))
            return GiftRpcServiceImpl(clock, ScheduleRpcServiceImpl(clock))
        }
        val id = createdId()
        openCollecting()
        schedule.setCreateUntil(end)
        val before = at(end.minusSeconds(1))
        val lock = assertIs<BeginEditResult.Success>(before.beginEdit(id, sender))
        assertEquals(true, before.refreshEdit(id, lock.lockToken))
        assertEquals(CollectGiftResult.Busy, before.collect(UUID.randomUUID(), id, recipient))

        assertEquals(false, at(end).refreshEdit(id, lock.lockToken))

        assertIs<CollectGiftResult.Success>(at(end).collect(UUID.randomUUID(), id, recipient))
    }

    @Test
    fun `a gift stored before the end date is still confirmed afterwards`(): Unit = runBlocking {
        val operation = UUID.randomUUID()
        val first = create(operation)
        schedule.setCreateUntil(past)

        assertEquals(first, create(operation))
    }

    @Test
    fun `after the end date gifts can still be collected`(): Unit = runBlocking {
        val id = createdId()
        openCollecting()
        schedule.setCreateUntil(past)

        assertIs<CollectGiftResult.Success>(service.collect(UUID.randomUUID(), id, recipient))
        assertEquals(BeginEditResult.AlreadyCollected, service.beginEdit(id, sender))
    }

    @Test
    fun `after the end date the sender can take an uncollected gift back`(): Unit = runBlocking {
        val id = createdId()
        openCollecting()
        schedule.setCreateUntil(past)

        val lock = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
        assertContentEquals(items, lock.items)
        assertEquals(WithdrawGiftResult.Withdrawn, service.withdraw(UUID.randomUUID(), id, lock.lockToken))
        assertEquals(CollectGiftResult.NotFound, service.collect(UUID.randomUUID(), id, recipient))
    }

    @Test
    fun `after the end date a change is refused and the lock released`(): Unit = runBlocking {
        val id = createdId()
        val lock = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
        schedule.setCreateUntil(past)

        val save = UUID.randomUUID()
        repeat(2) {
            assertEquals(SaveGiftResult.Ended, service.saveEdit(save, id, lock.lockToken, byteArrayOf(9), 1, true, "x"))
        }

        val again = assertIs<BeginEditResult.Success>(service.beginEdit(id, sender))
        assertContentEquals(items, again.items)
        assertEquals("", again.gift.message)
    }

    @Test
    fun `end date can be set and removed without touching the collect date`(): Unit = runBlocking {
        openCollecting()
        assertEquals(true, schedule.setCreateUntil(past).ended)

        val removed = schedule.setCreateUntil(null)

        assertEquals(null, removed.createUntil)
        assertEquals(false, removed.ended)
        assertEquals(true, removed.open)
    }

    @Test
    fun `lists and overview work without the items`(): Unit = runBlocking {
        createdId()
        openCollecting()

        assertEquals(1, service.overview(sender).sentCount)
        assertEquals(1, service.overview(recipient).receivedCount)
        assertEquals(1, service.findSent(sender).single().itemCount)
    }

    @Test
    fun `received gifts are counted per recipient until they are withdrawn`(): Unit = runBlocking {
        assertEquals(emptyMap(), service.receivedCounts())
        val other = UUID.randomUUID()
        val collected = createdId()
        service.create(UUID.randomUUID(), other, "Carol", recipient, "Bob", items, 1, false, "")
        val withdrawn = assertIs<CreateGiftResult.Success>(
            service.create(UUID.randomUUID(), sender, "Alice", other, "Carol", items, 1, false, ""),
        ).giftId
        openCollecting()
        assertIs<CollectGiftResult.Success>(service.collect(UUID.randomUUID(), collected, recipient))
        assertEquals(mapOf(recipient to 2, other to 1), service.receivedCounts())

        val lock = assertIs<BeginEditResult.Success>(service.beginEdit(withdrawn, sender))
        service.withdraw(UUID.randomUUID(), withdrawn, lock.lockToken)

        assertEquals(mapOf(recipient to 2), service.receivedCounts())
    }

    private companion object {
        @BeforeAll
        @JvmStatic
        fun startDatabase() {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable, "Docker is needed for the database")
            // Removed again by Testcontainers when the test JVM exits.
            val database = PostgreSQLContainer("postgres:17-alpine").apply { start() }
            R2dbcDatabase.connect(
                "r2dbc:postgresql://${database.username}:${database.password}@" +
                        "${database.host}:${database.firstMappedPort}/${database.databaseName}",
            )
        }
    }
}
