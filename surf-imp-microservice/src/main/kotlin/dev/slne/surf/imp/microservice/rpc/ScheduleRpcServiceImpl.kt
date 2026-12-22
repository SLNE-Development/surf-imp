package dev.slne.surf.imp.microservice.rpc

import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.api.gift.GiftStats
import dev.slne.surf.imp.core.rpc.ScheduleRpcService
import dev.slne.surf.imp.microservice.db.repository.GiftRepository
import dev.slne.surf.imp.microservice.db.repository.SettingsRepository
import dev.slne.surf.imp.microservice.logic.GiftRules
import dev.slne.surf.imp.microservice.logic.ImpClock
import java.time.Instant
import java.time.format.DateTimeParseException

/** Microservice side of [ScheduleRpcService]; the collect date is stored in the settings table. */
class ScheduleRpcServiceImpl(private val clock: ImpClock) : ScheduleRpcService {

    override suspend fun getSchedule(): CollectSchedule {
        val collectFrom = collectFrom()
        return CollectSchedule(collectFrom, GiftRules.isOpen(collectFrom, clock.now()))
    }

    override suspend fun setCollectFrom(collectFrom: Instant?): CollectSchedule {
        GiftWriteLock.withLock { SettingsRepository.set(SettingsRepository.COLLECT_FROM, collectFrom?.toString()) }
        return getSchedule()
    }

    override suspend fun stats(): GiftStats {
        val (open, collected) = GiftRepository.counts()
        return GiftStats(open, collected, getSchedule())
    }

    /** Whether gifts can be collected now. */
    suspend fun isOpen(): Boolean = GiftRules.isOpen(collectFrom(), clock.now())

    private suspend fun collectFrom(): Instant? = SettingsRepository.get(SettingsRepository.COLLECT_FROM)?.let {
        try {
            Instant.parse(it)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
