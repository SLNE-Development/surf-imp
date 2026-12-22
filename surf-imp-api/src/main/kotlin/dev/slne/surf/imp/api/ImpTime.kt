package dev.slne.surf.imp.api

import java.time.ZoneId

/** Times shown to players and typed by staff are local to this zone. */
object ImpTime {
    val ZONE: ZoneId = ZoneId.of("Europe/Berlin")
}
