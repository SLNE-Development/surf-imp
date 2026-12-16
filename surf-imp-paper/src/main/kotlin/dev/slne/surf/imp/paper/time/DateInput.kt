package dev.slne.surf.imp.paper.time

import dev.slne.surf.imp.api.ImpTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Reads collect dates typed by staff and formats dates for players, in [ImpTime.ZONE]. */
object DateInput {

    /** Example shown in error messages; the format of [parse]. */
    const val EXAMPLE = "2026-12-24T18:00"

    private val displayFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ImpTime.ZONE)

    /** Parses `yyyy-MM-ddTHH:mm` in [ImpTime.ZONE], so daylight saving time is applied; null if invalid. */
    fun parse(input: String): Instant? = try {
        LocalDateTime.parse(input.trim()).atZone(ImpTime.ZONE).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }

    /** `dd.MM.yyyy HH:mm` in [ImpTime.ZONE], as shown to players. */
    fun format(instant: Instant): String = displayFormat.format(instant)
}
