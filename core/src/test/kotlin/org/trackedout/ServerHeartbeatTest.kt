package org.trackedout

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.trackedout.client.models.Event
import java.io.IOException

class ServerHeartbeatTest {
    private val posted = mutableListOf<Event>()
    private val roster = PlayerRoster()
    private var failPosting = false
    private val heartbeat = ServerHeartbeat(
        postEvent = { if (failPosting) throw IOException("down") else posted += it },
        async = { it() },
        roster = roster,
    )

    @AfterEach
    fun resetRunContext() {
        RunContext.dungeonType = "default"
    }

    @Test
    fun `server-online carries the player count and the dungeon type`() {
        RunContext.dungeonType = "hungry-hermits"

        heartbeat.sendServerOnline(listOf("Ann", "Bob"))

        val event = posted.single()
        assertEquals("server-online", event.name)
        assertEquals("server", event.player)
        assertEquals(2, event.count)
        assertEquals(mapOf("dungeon-type" to "hungry-hermits"), event.metadata)
    }

    @Test
    fun `player-seen names the player`() {
        heartbeat.sendPlayerSeen("Ann")

        assertEquals("Ann", posted.single().player)
        assertEquals("player-seen", posted.single().name)
    }

    @Test
    fun `a join reports the count of active players and every player seen`() {
        roster.update(all = listOf("Ann", "Watcher"), active = listOf("Ann"))

        heartbeat.onPlayerJoined(listOf("Ann"))

        assertEquals(listOf("server-online", "player-seen", "player-seen"), posted.map { it.name })
        assertEquals(1, posted.first().count)
        assertEquals(listOf("Ann", "Watcher"), posted.drop(1).map { it.player })
    }

    @Test
    fun `a failing api does not throw`() {
        failPosting = true

        heartbeat.sendServerOnline(emptyList())
        heartbeat.sendPlayerSeen("Ann")
        heartbeat.sendServerClosing()

        assertEquals(emptyList<Event>(), posted)
    }

    @Test
    fun `closing is reported as a server event`() {
        heartbeat.sendServerClosing()

        assertEquals("server-closing", posted.single().name)
    }
}
