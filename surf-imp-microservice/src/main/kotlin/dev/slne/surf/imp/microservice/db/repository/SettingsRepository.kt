package dev.slne.surf.imp.microservice.db.repository

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.eq
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.deleteWhere
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.insert
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.selectAll
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.imp.microservice.db.table.SettingsTable
import kotlinx.coroutines.flow.singleOrNull

/** Database access for [SettingsTable]. */
object SettingsRepository {

    const val COLLECT_FROM = "collect_from"
    const val CREATE_UNTIL = "create_until"

    suspend fun get(key: String): String? = suspendTransaction {
        SettingsTable.selectAll().where { SettingsTable.key eq key }.singleOrNull()?.get(SettingsTable.value)
    }

    /** Stores [value] under [key], or removes the key for null. */
    suspend fun set(key: String, value: String?) = suspendTransaction {
        SettingsTable.deleteWhere { SettingsTable.key eq key }
        if (value != null) {
            SettingsTable.insert {
                it[SettingsTable.key] = key
                it[SettingsTable.value] = value
            }
        }
    }
}
