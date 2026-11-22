package org.trackedout

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.client.models.Event

class GameEventLogTest {
    private val posted = mutableListOf<Event>()
    private val log = GameEventLog { posted += it; it.copy(id = "stored") }

    @AfterEach
    fun reset() {
        RunContext.gameStarted = false
        RunContext.gameEnded = false
        RunContext.gameWon = false
    }

    private fun event(name: String) = Event(name = name, player = "Ann", x = 1.0, y = 2.0, z = 3.0, count = 1)

    @Test
    fun `the stored event is returned`() {
        assertEquals("stored", log.log(event("anything")).id)
    }

    @Test
    fun `game events set the run's state`() {
        log.log(event("game-started"))
        assertTrue(RunContext.gameStarted)
        assertFalse(RunContext.gameEnded)

        log.log(event("game-won"))
        assertTrue(RunContext.gameWon)

        log.log(event("game-ended"))
        assertTrue(RunContext.gameEnded)
    }

    @Test
    fun `an ended game runs the callback after marking the run ended`() {
        var endedWhenCalled = false

        log.log(event("game-ended")) { endedWhenCalled = RunContext.gameEnded }

        assertTrue(endedWhenCalled)
    }

    @Test
    fun `other events do not run the game ended callback`() {
        var called = false

        log.log(event("game-started")) { called = true }

        assertFalse(called)
    }

    @Test
    fun `handlers registered for the event run once with the event`() {
        val seen = mutableListOf<Event>()
        RunContext.addEventHandler("custom") { seen += it }

        log.log(event("custom"))
        log.log(event("custom"))

        assertEquals(1, seen.size)
        assertEquals("custom", seen.single().name)
    }

    @Test
    fun `a failing handler does not stop the others or the event`() {
        var secondRan = false
        RunContext.addEventHandler("custom") { throw IllegalStateException("boom") }
        RunContext.addEventHandler("custom") { secondRan = true }

        log.log(event("custom"))

        assertTrue(secondRan)
        assertEquals(1, posted.size)
    }
}
