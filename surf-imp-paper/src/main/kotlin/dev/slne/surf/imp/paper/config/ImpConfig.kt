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
) {
    companion object : SpongeYmlConfigClass<ImpConfig>(ImpConfig::class.java, plugin.dataPath, "config.yml")
}
