package dev.slne.surf.imp.paper

import com.github.shynixn.mccoroutine.folia.SuspendingJavaPlugin
import dev.slne.surf.imp.core.client.rabbit.RabbitService
import dev.slne.surf.imp.paper.command.impCommand
import dev.slne.surf.imp.paper.config.ImpConfig
import dev.slne.surf.imp.paper.gift.CollectTicker
import dev.slne.surf.imp.paper.gui.EditLockRefresher
import dev.slne.surf.imp.paper.gui.GiftEditor
import dev.slne.surf.imp.paper.i18n.registerTranslations
import dev.slne.surf.imp.paper.journal.Operations
import dev.slne.surf.imp.paper.listener.PaperListenerManager
import dev.slne.surf.imp.paper.random.RandomRecipients
import org.bukkit.plugin.java.JavaPlugin

/**
 * Paper entry point of surf-imp, the Secret Santa ("Wichteln") plugin. Players create gifts for each other at
 * the imp NPC; from the collect date on, recipients collect them there. The gifts live in the imp
 * microservice, which the plugin reaches through RabbitMQ.
 */
class PaperMain : SuspendingJavaPlugin() {
    private val collectTicker = CollectTicker()
    private val lockRefresher = EditLockRefresher()

    override suspend fun onLoadAsync() {
        registerTranslations(javaClass.classLoader, slF4JLogger)
    }

    override suspend fun onEnableAsync() {
        ImpConfig.init()
        RandomRecipients.logProblems()
        RabbitService.connect(dataPath)
        Operations.start()

        impCommand()
        PaperListenerManager.registerAll()
        collectTicker.start()
        lockRefresher.start()
    }

    override suspend fun onDisableAsync() {
        collectTicker.stop()
        lockRefresher.stop()
        // Before the connection closes: open editors are journaled, then the journal gets a moment to finish.
        GiftEditor.shutdown()
        Operations.shutdown()
        RabbitService.disconnect()
    }
}

/** The running plugin instance. */
val plugin get() = JavaPlugin.getPlugin(PaperMain::class.java)
