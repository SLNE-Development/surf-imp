package dev.slne.surf.imp.microservice.db.table

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.Table
import dev.slne.surf.database.columns.nativeUuid

/** The outcome of every item-moving call, by the caller's operation id, so a repeated call changes nothing. */
object OperationsTable : Table("imp_operations") {
    val operationId = nativeUuid("operation_id")

    /** Name of the result case. */
    val outcome = varchar("outcome", 32)

    /** The gift the outcome is about. */
    val giftId = long("gift_id").nullable()

    override val primaryKey = PrimaryKey(operationId)
}
