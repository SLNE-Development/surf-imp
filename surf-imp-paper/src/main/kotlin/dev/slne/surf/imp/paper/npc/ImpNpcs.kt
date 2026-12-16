package dev.slne.surf.imp.paper.npc

import dev.slne.surf.npc.api.SurfNpcApi
import dev.slne.surf.npc.api.npc.Npc
import dev.slne.surf.npc.api.npc.property.NpcProperty
import dev.slne.surf.npc.api.npc.property.NpcPropertyType

/**
 * Links between surf-npc NPCs and the imp. The NPC itself is created and styled with surf-npc (name,
 * skin, position); `/imp npc <npc>` only marks it with a property, so a click on it opens the gift menu.
 * Any number of NPCs can be linked.
 */
object ImpNpcs {

    private const val PROPERTY = "surf_imp_wichtel"

    fun isImp(npc: Npc) = npc.getProperty(PROPERTY) != null

    fun link(npc: Npc) = npc.addProperty(NpcProperty(PROPERTY, "true", NpcPropertyType.Types.STRING_TYPE))

    fun unlink(npc: Npc) = npc.removeProperty(PROPERTY)

    fun find(uniqueName: String): Npc? = SurfNpcApi.getNpc(uniqueName)

    /** Unique names of every NPC, for command suggestions. */
    fun names(): List<String> = SurfNpcApi.getNpcs().map { it.uniqueName }.sorted()

    /** Unique names of the NPCs linked to the imp. */
    fun linked(): List<String> = SurfNpcApi.getNpcs().filter(::isImp).map { it.uniqueName }.sorted()
}
