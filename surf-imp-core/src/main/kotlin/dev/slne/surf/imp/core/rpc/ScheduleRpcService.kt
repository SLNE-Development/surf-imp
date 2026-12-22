package dev.slne.surf.imp.core.rpc

import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.api.gift.GiftStats
import dev.slne.surf.rabbitmq.api.rpc.RpcService
import java.time.Instant

/** The network-wide collect date and end date, and numbers for staff. */
@RpcService
interface ScheduleRpcService {

    suspend fun getSchedule(): CollectSchedule

    /** Sets the collect date, or clears it with null; returns the new schedule. */
    suspend fun setCollectFrom(collectFrom: Instant?): CollectSchedule

    /** Sets from when on no new gifts can be created, or removes that end with null; returns the new schedule. */
    suspend fun setCreateUntil(createUntil: Instant?): CollectSchedule

    suspend fun stats(): GiftStats
}
