package dev.slne.surf.imp.paper.config

import dev.slne.surf.api.core.config.SpongeYmlConfigClass
import dev.slne.surf.imp.paper.plugin
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.spongepowered.configurate.objectmapping.meta.Comment

/** The `config.yml` of the plugin. */
@ConfigSerializable
data class ImpConfig(
    @field:Comment("Nexo item ID of the gift package recipients get at the imp and unwrap with a right click.")
    val packageItemId: String = "wichtel_geschenk",
    @field:Comment("Lets players give a gift to a random active player.")
    val randomRecipient: RandomRecipientConfig = RandomRecipientConfig(),
) {
    companion object : SpongeYmlConfigClass<ImpConfig>(ImpConfig::class.java, plugin.dataPath, "config.yml")
}

/** Who can be drawn as a random recipient. */
@ConfigSerializable
data class RandomRecipientConfig(
    @field:Comment("Whether the imp offers random recipients. Meant for the production network.")
    val enabled: Boolean = false,
    @field:Comment("Servers whose playtime counts: the server-display-name of surf-core's config.yml, case-sensitive.")
    val servers: List<String> = listOf("Survival"),
    @field:Comment("Hours a player must have played on these servers in total within the last days.")
    val minPlaytimeHours: Int = 3,
    @field:Comment("How many days back playtime counts.")
    val withinDays: Int = 7,
    @field:Comment("Never draw banned players. Needs surf-punish.")
    val excludeBanned: Boolean = true,
)
