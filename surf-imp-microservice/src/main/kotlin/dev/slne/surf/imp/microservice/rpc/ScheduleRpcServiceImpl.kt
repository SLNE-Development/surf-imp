package dev.slne.surf.imp.microservice.rpc

import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.gift.CollectSchedule
import dev.slne.surf.imp.api.gift.GiftStats
import dev.slne.surf.imp.core.rpc.ScheduleRpcService
import dev.slne.surf.imp.microservice.db.repository.GiftRepository
import dev.slne.surf.imp.microservice.db.repository.SettingsRepository
import dev.slne.surf.imp.microservice.logic.GiftRules
import dev.slne.surf.imp.microservice.logic.ImpClock
import java.time.Instant
import java.time.format.DateTimeParseException

/** Microservice side of [ScheduleRpcService]; the dates are stored in the settings table. */
class ScheduleRpcServiceImpl(private val clock: ImpClock) : ScheduleRpcService {

    private val log = logger()

    override suspend fun getSchedule(): CollectSchedule {
        val collectFrom = date(SettingsRepository.COLLECT_FROM)
        val createUntil = date(SettingsRepository.CREATE_UNTIL)
        val now = clock.now()
        return CollectSchedule(
            collectFrom, GiftRules.isOpen(collectFrom, now), createUntil, GiftRules.hasEnded(createUntil, now),
        )
    }

    override suspend fun setCollectFrom(collectFrom: Instant?): CollectSchedule {
        GiftWriteLock.withLock { SettingsRepository.set(SettingsRepository.COLLECT_FROM, collectFrom?.toString()) }
        return getSchedule()
    }

    override suspend fun setCreateUntil(createUntil: Instant?): CollectSchedule {
        GiftWriteLock.withLock { SettingsRepository.set(SettingsRepository.CREATE_UNTIL, createUntil?.toString()) }
        return getSchedule()
    }

    override suspend fun stats(): GiftStats {
        val (open, collected) = GiftRepository.counts()
        return GiftStats(open, collected, getSchedule())
    }

    /** Whether gifts can be collected now. */
    suspend fun isOpen(): Boolean = GiftRules.isOpen(date(SettingsRepository.COLLECT_FROM), clock.now())

    /** Whether no new gifts can be created anymore. */
    suspend fun hasEnded(): Boolean = GiftRules.hasEnded(date(SettingsRepository.CREATE_UNTIL), clock.now())

    /** The date stored under [key]; null if there is none or it is unreadable, which is logged. */
    private suspend fun date(key: String): Instant? = SettingsRepository.get(key)?.let {
        try {
            Instant.parse(it)
        } catch (_: DateTimeParseException) {
            log.atSevere().log("Setting '%s' holds no date and is ignored: '%s'", key, it)
            null
        }
    }
}
