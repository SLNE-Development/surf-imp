package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.journal.Operations
import dev.slne.surf.imp.paper.journal.PendingOp
import dev.slne.surf.imp.paper.plugin
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withContext
import org.bukkit.entity.Player

/** Unwraps gift packages. */
object PackageService {

    /** Players whose package is being unwrapped, so repeated clicks do nothing meanwhile. */
    private val unwrapping: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    /** Unwraps the package [binding] the player right-clicked; must run on the player's thread. */
    fun unwrap(player: Player, binding: GiftPackage.Binding) {
        if (binding.recipient != player.uniqueId) return player.sendTranslated("imp.package.not-yours")
        if (Operations.isPending(binding.giftId)) return player.sendTranslated("imp.gift.pending")
        if (!unwrapping.add(player.uniqueId)) return
        plugin.launch {
            try {
                unwrapNow(player, binding.giftId)
            } finally {
                unwrapping.remove(player.uniqueId)
            }
        }
    }

    private suspend fun unwrapNow(player: Player, giftId: ULong) {
        // Looked into first: a package whose contents do not fit stays closed.
        val outcome = rpcCall { giftRpc.findPackage(giftId, player.uniqueId) }
        if (outcome !is RpcOutcome.Ok) return player.sendTranslated("imp.common.unavailable")
        val contents = when (val result = outcome.value) {
            is OpenGiftResult.Success -> result
            OpenGiftResult.NotFound -> return player.sendTranslated("imp.package.gone")
        }
        if (!player.isOnline) return
        withContext(plugin.entityDispatcher(player)) { reserve(player, giftId, contents) }
    }

    /** Takes the package from [player] and unwraps it, if it is still there and its contents fit. */
    private fun reserve(player: Player, giftId: ULong, contents: OpenGiftResult.Success) {
        // Looked up again: it may have been moved away meanwhile. Includes the off hand.
        val item = player.inventory.contents.firstOrNull { GiftPackage.read(it)?.giftId == giftId } ?: return

        val storage = player.inventory.storageContents
        // The package itself frees its slot.
        val slot = storage.indexOfFirst { GiftPackage.read(it)?.giftId == giftId }
        if (slot >= 0 && storage[slot]?.amount == 1) storage[slot] = null
        val book = GiftBook.create(player.language(), contents.senderName, player.name, contents.message)
        if (!InventorySpace.fits(storage, GiftItems.decode(contents.items) + listOfNotNull(book))) {
            return player.sendTranslated("imp.collect.no-space")
        }

        val op = PendingOp.Unwrap(giftId, player.name, player.language(), GiftItems.encode(listOf(item.asOne())))
        Operations.submit(player, op) { item.amount -= 1 }
    }
}
