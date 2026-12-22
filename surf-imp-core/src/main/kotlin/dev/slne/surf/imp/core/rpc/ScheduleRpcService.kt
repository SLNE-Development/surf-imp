package dev.slne.surf.imp.core.rpc

import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.api.gift.GiftStats
import dev.slne.surf.rabbitmq.api.rpc.RpcService
import java.time.Instant

/** The network-wide collect date, and numbers for staff. */
@RpcService
interface ScheduleRpcService {

    suspend fun getSchedule(): CollectSchedule

    /** Sets the collect date, or clears it with null; returns the new schedule. */
    suspend fun setCollectFrom(collectFrom: Instant?): CollectSchedule

    suspend fun stats(): GiftStats
}
