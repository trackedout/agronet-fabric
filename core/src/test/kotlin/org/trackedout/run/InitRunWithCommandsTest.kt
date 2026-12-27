package org.trackedout.run

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InitRunWithCommandsTest {
    private val ran = mutableListOf<String>()

    @Test
    fun `runs the commands in order`() {
        runInitRunWithCommands(listOf("time set 6000", "function do2:setup")) { ran += it; emptyList() }

        assertEquals(listOf("time set 6000", "function do2:setup"), ran)
    }

    @Test
    fun `runs the next command after one fails`() {
        runInitRunWithCommands(listOf("bad", "time set 6000")) { command ->
            if (command == "bad") throw IllegalArgumentException("Unknown command")
            ran += command
            emptyList()
        }

        assertEquals(listOf("time set 6000"), ran)
    }

    @Test
    fun `runs nothing for a league without commands`() {
        runInitRunWithCommands(null) { ran += it; emptyList() }

        assertTrue(ran.isEmpty())
    }
}
