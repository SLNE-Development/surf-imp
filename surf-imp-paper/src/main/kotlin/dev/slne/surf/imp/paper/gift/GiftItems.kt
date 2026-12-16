package dev.slne.surf.imp.paper.gift

import org.bukkit.inventory.ItemStack

/** Converts gift contents between items and the bytes stored by the microservice. */
object GiftItems {

    fun encode(items: List<ItemStack>): ByteArray =
        if (items.isEmpty()) ByteArray(0) else ItemStack.serializeItemsAsBytes(items)

    fun decode(bytes: ByteArray): List<ItemStack> =
        if (bytes.isEmpty()) emptyList() else ItemStack.deserializeItemsFromBytes(bytes).filterNot { it.isEmpty }
}
