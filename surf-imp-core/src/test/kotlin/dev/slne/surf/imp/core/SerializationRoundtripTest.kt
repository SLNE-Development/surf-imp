package dev.slne.surf.imp.core

import dev.slne.surf.api.core.serializer.SurfSerializerModule
import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.api.gift.GiftOverview
import dev.slne.surf.imp.api.gift.GiftStats
import dev.slne.surf.imp.api.gift.ReceivedGift
import dev.slne.surf.imp.api.result.BeginEditResult
import dev.slne.surf.imp.api.result.CollectGiftResult
import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Same serializers surf-rabbitmq uses: the surf-api defaults. */
@OptIn(ExperimentalSerializationApi::class)
private val cbor = Cbor {
    serializersModule = SurfSerializerModule.all
}

/** Encodes [value] to bytes and decodes it again, like a trip through RabbitMQ. */
private inline fun <reified T> roundtrip(value: T): T =
    cbor.decodeFromByteArray(cbor.encodeToByteArray(value))

/** Verifies that every type sent between plugin and microservice survives serialization unchanged. */
class SerializationRoundtripTest {

    private val sender = UUID.fromString("c926568e-d50f-4b97-851f-65415c131e3b")
    private val recipient = UUID.fromString("0f4b3c1e-8f0a-4a57-9d5b-1d2a3e4f5a6b")
    private val items = byteArrayOf(1, 2, 3, 4)

    private val gift = Gift(
        id = 7u,
        sender = sender,
        senderName = "Alice",
        recipient = recipient,
        recipientName = "Bob",
        items = items,
        anonymous = true,
        createdAt = Instant.parse("2026-12-01T10:00:00Z"),
        collectedAt = null,
        message = "Frohes Fest",
        openedAt = null,
    )

    private val schedule = CollectSchedule(Instant.parse("2026-12-24T17:00:00Z"), open = false)

    @Test
    fun `gift keeps every field`() {
        val result = roundtrip(gift)
        assertEquals(gift.id, result.id)
        assertEquals(sender, result.sender)
        assertEquals("Alice", result.senderName)
        assertEquals(recipient, result.recipient)
        assertEquals("Bob", result.recipientName)
        assertContentEquals(items, result.items)
        assertEquals(true, result.anonymous)
        assertEquals(gift.createdAt, result.createdAt)
        assertNull(result.collectedAt)
        assertEquals("Frohes Fest", result.message)
    }

    @Test
    fun `overview with received gifts`() {
        val overview = GiftOverview(listOf(gift), listOf(ReceivedGift(8u, null, items)), schedule)
        val result = roundtrip(overview)
        assertEquals(schedule, result.schedule)
        assertEquals(listOf(gift), result.sent)
        assertNull(result.received.single().senderName)
        assertContentEquals(items, result.received.single().items)
    }

    @Test
    fun `schedule without date`() {
        assertEquals(CollectSchedule(null, false), roundtrip(CollectSchedule(null, false)))
    }

    @Test
    fun `stats`() {
        assertEquals(GiftStats(3, 2, schedule), roundtrip(GiftStats(3, 2, schedule)))
    }

    @Test
    fun `create results`() {
        assertEquals(gift, assertIs<CreateGiftResult.Success>(roundtrip<CreateGiftResult>(CreateGiftResult.Success(gift))).gift)
        assertEquals(CreateGiftResult.AlreadyGifted, roundtrip<CreateGiftResult>(CreateGiftResult.AlreadyGifted))
    }

    @Test
    fun `edit results`() {
        val token = UUID.randomUUID()
        val begin = assertIs<BeginEditResult.Success>(roundtrip<BeginEditResult>(BeginEditResult.Success(gift, token)))
        assertEquals(token, begin.lockToken)
        assertEquals(BeginEditResult.Busy, roundtrip<BeginEditResult>(BeginEditResult.Busy))
        assertIs<SaveGiftResult.Saved>(roundtrip<SaveGiftResult>(SaveGiftResult.Saved(gift)))
        assertEquals(SaveGiftResult.LockLost, roundtrip<SaveGiftResult>(SaveGiftResult.LockLost))
        assertIs<WithdrawGiftResult.Withdrawn>(roundtrip<WithdrawGiftResult>(WithdrawGiftResult.Withdrawn(gift)))
    }

    @Test
    fun `collect result keeps the sender`() {
        val result = assertIs<CollectGiftResult.Success>(
            roundtrip<CollectGiftResult>(CollectGiftResult.Success(null, sender, "Bob")),
        )
        assertNull(result.senderName)
        assertEquals(sender, result.sender)
        assertEquals(CollectGiftResult.NotOpen, roundtrip<CollectGiftResult>(CollectGiftResult.NotOpen))
    }

    @Test
    fun `package contents`() {
        val result = assertIs<OpenGiftResult.Success>(
            roundtrip<OpenGiftResult>(OpenGiftResult.Success(items, null, "Frohes Fest")),
        )
        assertContentEquals(items, result.items)
        assertNull(result.senderName)
        assertEquals("Frohes Fest", result.message)
        assertEquals(OpenGiftResult.NotFound, roundtrip<OpenGiftResult>(OpenGiftResult.NotFound))
    }
}
