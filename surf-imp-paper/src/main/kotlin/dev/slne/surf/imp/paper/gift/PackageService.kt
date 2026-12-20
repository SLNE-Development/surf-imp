package dev.slne.surf.imp.paper.gift

import com.github.shynixn.mccoroutine.folia.entityDispatcher
import com.github.shynixn.mccoroutine.folia.launch
import dev.slne.surf.api.core.util.logger
import dev.slne.surf.imp.api.result.OpenGiftResult
import dev.slne.surf.imp.core.client.rpc.RpcOutcome
import dev.slne.surf.imp.core.client.rpc.giftRpc
import dev.slne.surf.imp.core.client.rpc.rpcCall
import dev.slne.surf.imp.paper.i18n.language
import dev.slne.surf.imp.paper.i18n.sendTranslated
import dev.slne.surf.imp.paper.plugin
import kotlinx.coroutines.withContext
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Unwraps gift packages. */
object PackageService {

    private val log = logger()

    /** Players whose package is being unwrapped, so repeated clicks do nothing meanwhile. */
    private val unwrapping: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    private val sound = Sound.sound(Key.key("entity.player.levelup"), Sound.Source.MASTER, 0.6f, 1.6f)

    /** Unwraps the package [binding] the player right-clicked; must run on the player's thread. */
    fun unwrap(player: Player, binding: GiftPackage.Binding) {
        if (binding.recipient != player.uniqueId) return player.sendTranslated("imp.package.not-yours")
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
        val fallback = player.location
        // Looked into first: a package that does not fit stays closed.
        val contents = load(player) { giftRpc.findPackage(giftId, player.uniqueId) } ?: return
        if (!player.isOnline) return
        val fits = withContext(plugin.entityDispatcher(player)) {
            val storage = player.inventory.storageContents
            // The package itself frees its slot.
            val slot = storage.indexOfFirst { GiftPackage.read(it)?.giftId == giftId }
            if (slot >= 0 && storage[slot]?.amount == 1) storage[slot] = null
            InventorySpace.fits(storage, unpack(player, contents))
        }
        if (!fits) return player.sendTranslated("imp.collect.no-space")

        val opened = load(player) { giftRpc.openPackage(giftId, player.uniqueId) } ?: return
        if (player.isOnline) {
            withContext(plugin.entityDispatcher(player)) {
                removePackage(player, giftId)
                ItemReturn.give(player, unpack(player, opened))
                val sender = opened.senderName
                if (sender == null) {
                    player.sendTranslated("imp.package.opened-anonymous")
                } else {
                    player.sendTranslated("imp.package.opened", "sender" to sender)
                }
                if (opened.message.isNotEmpty()) player.sendTranslated("imp.package.book-hint")
                player.playSound(sound)
            }
        } else {
            log.atWarning().log("%s left while unwrapping gift %s, items dropped", player.name, giftId)
            ItemReturn.giveLater(player, unpack(player, opened), fallback)
        }
    }

    /** The contents the microservice returned, or null after telling the player why there are none. */
    private suspend fun load(player: Player, call: suspend () -> OpenGiftResult): OpenGiftResult.Success? {
        val outcome = rpcCall { call() }
        if (outcome !is RpcOutcome.Ok) {
            player.sendTranslated("imp.common.unavailable")
            return null
        }
        return when (val result = outcome.value) {
            is OpenGiftResult.Success -> result
            OpenGiftResult.NotFound -> {
                player.sendTranslated("imp.package.gone")
                null
            }
        }
    }

    /** The items of the package and, if there is a message, its book. */
    private fun unpack(player: Player, contents: OpenGiftResult.Success): List<ItemStack> =
        GiftItems.decode(contents.items) +
            listOfNotNull(GiftBook.create(player.language(), contents.senderName, player.name, contents.message))

    private fun removePackage(player: Player, giftId: ULong) {
        val item = player.inventory.contents.firstOrNull { GiftPackage.read(it)?.giftId == giftId } ?: return
        item.amount -= 1
    }
}
