package dev.slne.surf.imp.microservice.db.repository

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.eq
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.insert
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.selectAll
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.imp.microservice.db.table.OperationsTable
import kotlinx.coroutines.flow.singleOrNull
import java.util.UUID

/** Database access for [OperationsTable]. Joins an outer transaction if one is open. */
object OperationRepository {

    /** The stored outcome of an operation. */
    data class Record(val outcome: String, val giftId: ULong?)

    suspend fun find(operationId: UUID): Record? = suspendTransaction {
        OperationsTable.selectAll()
            .where { OperationsTable.operationId eq operationId }
            .singleOrNull()
            ?.let { Record(it[OperationsTable.outcome], it[OperationsTable.giftId]?.toULong()) }
    }

    suspend fun insert(operationId: UUID, record: Record) {
        suspendTransaction {
            OperationsTable.insert {
                it[OperationsTable.operationId] = operationId
                it[outcome] = record.outcome
                it[giftId] = record.giftId?.toLong()
            }
        }
    }
}
