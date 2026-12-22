package dev.slne.surf.imp.microservice.db.repository

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.ResultRow
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.and
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.count
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.eq
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.isNotNull
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.isNull
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.deleteWhere
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.insertReturning
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.select
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.selectAll
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.update
import dev.slne.surf.imp.api.gift.Gift
import dev.slne.surf.imp.microservice.db.table.GiftsTable
import dev.slne.surf.imp.microservice.logic.GiftLock
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.singleOrNull
import kotlinx.coroutines.flow.toList
import java.time.Instant
import java.util.UUID

/** Database access for [GiftsTable]. Joins an outer transaction if one is open. */
object GiftRepository {

    private fun ResultRow.toGift() = Gift(
        id = this[GiftsTable.id].value,
        sender = this[GiftsTable.sender],
        senderName = this[GiftsTable.senderName],
        recipient = this[GiftsTable.recipient],
        recipientName = this[GiftsTable.recipientName],
        itemCount = this[GiftsTable.itemCount],
        anonymous = this[GiftsTable.anonymous],
        createdAt = this[GiftsTable.createdAt].toInstant(),
        collectedAt = this[GiftsTable.collectedAt],
        message = this[GiftsTable.message],
        openedAt = this[GiftsTable.openedAt],
    )

    /** Every column but the item blob, which only editing and unwrapping need. */
    private val summaryColumns by lazy { GiftsTable.columns - GiftsTable.items }

    private fun ResultRow.toLock() = GiftLock(this[GiftsTable.lockToken], this[GiftsTable.lockedUntil])

    suspend fun insert(
        sender: UUID,
        senderName: String,
        recipient: UUID,
        recipientName: String,
        items: ByteArray,
        itemCount: Int,
        anonymous: Boolean,
        message: String,
    ): Gift = suspendTransaction {
        GiftsTable.insertReturning {
            it[GiftsTable.sender] = sender
            it[GiftsTable.senderName] = senderName
            it[GiftsTable.recipient] = recipient
            it[GiftsTable.recipientName] = recipientName
            it[GiftsTable.items] = ExposedBlob(items)
            it[GiftsTable.itemCount] = itemCount
            it[GiftsTable.anonymous] = anonymous
            it[GiftsTable.message] = message
        }.single().toGift()
    }

    /** Whether [sender] already gave [recipient] a gift, open or collected. */
    suspend fun exists(sender: UUID, recipient: UUID): Boolean = suspendTransaction {
        GiftsTable.selectAll()
            .where { (GiftsTable.sender eq sender) and (GiftsTable.recipient eq recipient) }
            .count() > 0
    }

    /** The gift with its current lock, or null if it does not exist. */
    suspend fun findWithLock(id: ULong): Pair<Gift, GiftLock>? = suspendTransaction {
        GiftsTable.select(summaryColumns).where { GiftsTable.id eq id }.singleOrNull()?.let { it.toGift() to it.toLock() }
    }

    /** The serialized items of the gift, or null if it does not exist. */
    suspend fun findItems(id: ULong): ByteArray? = suspendTransaction {
        GiftsTable.select(GiftsTable.items).where { GiftsTable.id eq id }.singleOrNull()?.get(GiftsTable.items)?.bytes
    }

    suspend fun findBySender(sender: UUID): List<Gift> = suspendTransaction {
        GiftsTable.select(summaryColumns)
            .where { GiftsTable.sender eq sender }
            .map { it.toGift() }
            .toList()
    }

    /** The gifts [recipient] has not collected yet. */
    suspend fun findOpenForRecipient(recipient: UUID): List<Gift> = suspendTransaction {
        GiftsTable.select(summaryColumns)
            .where { (GiftsTable.recipient eq recipient) and GiftsTable.collectedAt.isNull() }
            .map { it.toGift() }
            .toList()
    }

    suspend fun countBySender(sender: UUID): Long = suspendTransaction {
        GiftsTable.select(GiftsTable.id).where { GiftsTable.sender eq sender }.count()
    }

    suspend fun countOpenForRecipient(recipient: UUID): Long = suspendTransaction {
        GiftsTable.select(GiftsTable.id)
            .where { (GiftsTable.recipient eq recipient) and GiftsTable.collectedAt.isNull() }
            .count()
    }

    /** Number of gifts, open and collected, of every recipient. */
    suspend fun countByRecipient(): Map<UUID, Int> = suspendTransaction {
        val gifts = GiftsTable.id.count()
        GiftsTable.select(GiftsTable.recipient, gifts)
            .groupBy(GiftsTable.recipient)
            .map { it[GiftsTable.recipient] to it[gifts].toInt() }
            .toList()
            .toMap()
    }

    suspend fun updateLock(id: ULong, token: UUID?, until: Instant?) = suspendTransaction {
        GiftsTable.update({ GiftsTable.id eq id }) {
            it[lockToken] = token
            it[lockedUntil] = until
        }
    }

    /** Replaces the contents of a gift and releases its lock. */
    suspend fun updateContent(id: ULong, items: ByteArray, itemCount: Int, anonymous: Boolean, message: String) = suspendTransaction {
        GiftsTable.update({ GiftsTable.id eq id }) {
            it[GiftsTable.items] = ExposedBlob(items)
            it[GiftsTable.itemCount] = itemCount
            it[GiftsTable.anonymous] = anonymous
            it[GiftsTable.message] = message
            it[lockToken] = null
            it[lockedUntil] = null
        }
    }

    suspend fun delete(id: ULong): Boolean = suspendTransaction {
        GiftsTable.deleteWhere { GiftsTable.id eq id } > 0
    }

    /** Marks an open gift collected; false if it was collected already or is gone. */
    suspend fun markCollected(id: ULong, at: Instant): Boolean = suspendTransaction {
        GiftsTable.update({ (GiftsTable.id eq id) and GiftsTable.collectedAt.isNull() }) {
            it[collectedAt] = at
            it[lockToken] = null
            it[lockedUntil] = null
        } > 0
    }

    /** Marks a collected package unwrapped; false if it was unwrapped already or is not collected. */
    suspend fun markOpened(id: ULong, at: Instant): Boolean = suspendTransaction {
        GiftsTable.update({
            (GiftsTable.id eq id) and GiftsTable.collectedAt.isNotNull() and GiftsTable.openedAt.isNull()
        }) {
            it[openedAt] = at
        } > 0
    }

    /** Number of open and of collected gifts. */
    suspend fun counts(): Pair<Long, Long> = suspendTransaction {
        val open = GiftsTable.selectAll().where { GiftsTable.collectedAt.isNull() }.count()
        val collected = GiftsTable.selectAll().where { GiftsTable.collectedAt.isNotNull() }.count()
        open to collected
    }
}
