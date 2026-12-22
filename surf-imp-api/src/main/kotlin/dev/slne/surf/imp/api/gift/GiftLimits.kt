package dev.slne.surf.imp.api.gift

import kotlin.time.Duration.Companion.minutes

/** Limits shared by plugin and microservice. */
object GiftLimits {

    /**
     * Largest serialized gift contents. The `items` column is a MariaDB BLOB, which holds at most 64 KiB;
     * larger contents are refused instead of being cut off by the database.
     */
    const val MAX_ITEM_BYTES = 60_000

    /** Longest message a sender can add to a gift. */
    const val MAX_MESSAGE_LENGTH = 500

    /** Longest Minecraft player name. */
    const val MAX_NAME_LENGTH = 16

    /**
     * How long an edit lock lasts without being refreshed. The plugin refreshes the locks of open editors well
     * within this time; a lock of a server that crashed runs out on its own.
     */
    val EDIT_LOCK_DURATION = 5.minutes
}
