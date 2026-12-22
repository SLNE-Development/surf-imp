package dev.slne.surf.imp.paper.util

import dev.slne.surf.api.paper.permission.PermissionRegistry

/** Permissions of `/imp`; players need none, they only use the NPC. */
object ImpPermissions : PermissionRegistry() {
    private const val PREFIX = "surf.imp"
    private const val COMMAND = "$PREFIX.command"

    /** Base permission; required for every subcommand. */
    val COMMAND_IMP = create("$COMMAND.imp")

    val COMMAND_INFO = create("$COMMAND_IMP.info")

    /** Linking surf-npc NPCs to the imp. */
    val COMMAND_NPC = create("$COMMAND_IMP.npc")

    /** Setting the collect date. */
    val COMMAND_DATE = create("$COMMAND_IMP.date")

    /** Setting the end date. */
    val COMMAND_END = create("$COMMAND_IMP.end")

    /** Reloading the config. */
    val COMMAND_RELOAD = create("$COMMAND_IMP.reload")
}
