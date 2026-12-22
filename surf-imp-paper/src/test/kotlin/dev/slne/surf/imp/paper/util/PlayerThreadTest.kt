package dev.slne.surf.imp.paper.util

import io.papermc.paper.threadedregions.scheduler.EntityScheduler
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bukkit.plugin.Plugin
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class PlayerThreadTest {

    private inline fun <reified T : Any> proxy(crossinline call: (Array<Any?>) -> Any?): T =
        T::class.java.cast(
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, args -> call(args) },
        )

    private val plugin = proxy<Plugin> { null }

    /** A scheduler whose `execute` calls the callback at [callback], or none and returns false for null. */
    private fun scheduler(callback: Int?) = proxy<EntityScheduler> { args ->
        if (callback != null) (args[callback] as Runnable).run()
        callback != null
    }

    private fun <T> run(callback: Int?, block: () -> T): T? = runBlocking {
        withTimeout(5.seconds) { scheduler(callback).runOrNull(plugin, block) }
    }

    @Test
    fun `returns the result`() {
        assertEquals(42, run(RUN) { 42 })
    }

    @Test
    fun `an exception reaches the caller`() {
        assertFailsWith<IllegalStateException> { run(RUN) { error("broken") } }
    }

    @Test
    fun `returns null if the player leaves before it runs`() {
        assertNull(run(RETIRED) { 42 })
    }

    @Test
    fun `returns null if the player is gone already`() {
        assertNull(run(null) { 42 })
    }

    private companion object {
        /** Positions of the callbacks in `EntityScheduler.execute`. */
        const val RUN = 1
        const val RETIRED = 2
    }
}
