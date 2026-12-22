package dev.slne.surf.imp.paper.random

import dev.slne.surf.punish.api.common.user.PunishmentUser
import java.util.UUID

/** All access to surf-punish classes stays in here, so the plugin still loads without surf-punish. */
internal object BanLookup {

    suspend fun isBanned(player: UUID): Boolean = PunishmentUser.byUuid(player).fetchBans(onlyActive = true).isNotEmpty()
}
