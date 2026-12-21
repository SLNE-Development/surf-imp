package dev.slne.surf.imp.microservice

import com.google.auto.service.AutoService
import dev.slne.surf.database.DatabaseApi
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.imp.core.rpc.GiftRpcService
import dev.slne.surf.imp.core.rpc.ScheduleRpcService
import dev.slne.surf.imp.microservice.db.table.GiftsTable
import dev.slne.surf.imp.microservice.db.table.OperationsTable
import dev.slne.surf.imp.microservice.db.table.SettingsTable
import dev.slne.surf.imp.microservice.logic.ImpClock
import dev.slne.surf.imp.microservice.rpc.GiftRpcServiceImpl
import dev.slne.surf.imp.microservice.rpc.ScheduleRpcServiceImpl
import dev.slne.surf.microservice.api.microservice.Microservice
import dev.slne.surf.rabbitmq.api.ServerRabbitMQApi
import kotlin.io.path.Path

/**
 * Entry point of the imp (Secret Santa) microservice. It owns the database and answers the RPC calls of the
 * Paper plugins via RabbitMQ. Exactly one instance may run, because writes are serialized in memory.
 */
@AutoService(Microservice::class)
class ImpMicroservice : Microservice() {
    override val dataPath = Path("config")
    val databaseApi = DatabaseApi.create(dataPath)
    val rabbitApi = ServerRabbitMQApi.create("surf-imp", dataPath)

    override suspend fun onBootstrap(args: List<String>) {
        // Also adds columns that are new since the tables were first created.
        suspendTransaction { SchemaUtils.createMissingTablesAndColumns(GiftsTable, SettingsTable, OperationsTable) }

        val clock = ImpClock()
        val schedule = ScheduleRpcServiceImpl(clock)
        rabbitApi.registerRpcService<ScheduleRpcService>(schedule)
        rabbitApi.registerRpcService<GiftRpcService>(GiftRpcServiceImpl(clock, schedule))
        rabbitApi.freezeAndConnect()
    }

    override suspend fun onDisable() {
        rabbitApi.disconnect()
        databaseApi.shutdown()
    }
}
