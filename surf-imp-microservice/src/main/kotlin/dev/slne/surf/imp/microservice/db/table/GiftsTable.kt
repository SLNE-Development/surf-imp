package dev.slne.surf.imp.microservice.db.table

import dev.slne.surf.database.columns.nativeUuid
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.javatime.timestamp
import dev.slne.surf.database.table.AuditableLongIdTable
import dev.slne.surf.imp.api.gift.GiftLimits

/** Secret Santa gifts. A sender can give each recipient exactly one gift. */
object GiftsTable : AuditableLongIdTable("imp_gifts") {
    val sender = nativeUuid("sender").index()

    /** Name of the sender when the gift was created; shown to the recipient unless [anonymous]. */
    val senderName = varchar("sender_name", GiftLimits.MAX_NAME_LENGTH)
    val recipient = nativeUuid("recipient").index()
    val recipientName = varchar("recipient_name", GiftLimits.MAX_NAME_LENGTH)

    /** Items serialized with `ItemStack.serializeItemsAsBytes`; opaque to the microservice. */
    val items = blob("items")

    /** Number of item stacks in [items], for lists. */
    val itemCount = integer("item_count").default(0)

    /** Whether the recipient does not see who sent the gift. */
    val anonymous = bool("anonymous").default(false)

    /** Token of the editor that locked the gift; null when nobody ever edited it or the lock was released. */
    val lockToken = nativeUuid("lock_token").nullable()

    /** Until when [lockToken] blocks collecting and other editors. */
    val lockedUntil = timestamp("locked_until").nullable()

    /** When the recipient collected the gift; null while it is open and the sender may still change it. */
    val collectedAt = timestamp("collected_at").nullable()

    /** The sender's message; empty for none. */
    val message = varchar("message", GiftLimits.MAX_MESSAGE_LENGTH).default("")

    /** When the recipient unwrapped the package; null before that. */
    val openedAt = timestamp("opened_at").nullable()

    init {
        uniqueIndex("imp_gifts_sender_recipient_uq", sender, recipient)
    }
}
