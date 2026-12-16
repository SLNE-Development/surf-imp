package dev.slne.surf.imp.paper.listener

import dev.slne.surf.api.paper.event.register

/** Registers every Bukkit listener of the plugin. */
object PaperListenerManager {

    fun registerAll() {
        GiftEditorListener.register()
        NpcInteractListener.register()
        PlayerJoinListener.register()
    }
}
