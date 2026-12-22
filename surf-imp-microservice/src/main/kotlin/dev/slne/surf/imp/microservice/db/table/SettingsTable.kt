package dev.slne.surf.imp.microservice.db.table

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.Table

/** Network-wide settings as key-value pairs, e.g. the collect date. */
object SettingsTable : Table("imp_settings") {
    val key = varchar("setting_key", 64)
    val value = varchar("setting_value", 255)

    override val primaryKey = PrimaryKey(key)
}
