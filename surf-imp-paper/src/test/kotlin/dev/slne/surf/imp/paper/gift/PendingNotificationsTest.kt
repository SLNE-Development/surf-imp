package dev.slne.surf.imp.paper.gift

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals

class PendingNotificationsTest {

    @Test
    fun `only failed players are tried again`(): Unit = runBlocking {
        val reached = UUID.randomUUID()
        val unreachable = UUID.randomUUID()
        val pending = PendingNotifications()
        pending.add(listOf(reached, unreachable))

        pending.flush { it == reached }
        val again = mutableListOf<UUID>()
        pending.flush { again.add(it) }

        assertEquals(listOf(unreachable), again)
    }
}
