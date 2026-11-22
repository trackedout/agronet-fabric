package org.trackedout.tasks

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.trackedout.RunContext
import org.trackedout.client.models.Claim
import org.trackedout.client.models.Event
import org.trackedout.client.models.Task
import org.trackedout.run.ClaimStore
import java.time.Instant

class TaskRunnerTest {
    private class FakeTaskStore(val tasks: List<Task>) : TaskStore {
        val inProgress = mutableListOf<String?>()
        override fun scheduledTasksOf(server: String) = tasks
        override fun markInProgress(task: Task) {
            inProgress += task.id
        }
    }

    private class FakeClaims(val claims: List<Claim>) : ClaimStore {
        override fun acquiredClaimsOf(server: String) = claims
        override fun markInUse(claim: Claim, server: String, metadata: Map<String, String>) = Unit
    }

    private class FakeHost(var players: List<String> = emptyList(), var knownPlayers: Set<String> = emptySet()) : TaskHost {
        var stopped = false
        val broadcasts = mutableListOf<String>()
        val proxyMessages = mutableListOf<Pair<String, List<String>>>()
        override fun onlinePlayerNames() = players
        override fun stopServer() {
            stopped = true
        }

        override fun broadcast(message: String) {
            broadcasts += message
        }

        override fun sendProxyMessage(playerName: String, arguments: List<String>): Boolean {
            if (playerName !in knownPlayers) return false
            proxyMessages += playerName to arguments
            return true
        }
    }

    private val serverStart = Instant.parse("2026-01-01T00:00:00Z")
    private val events = mutableListOf<Event>()
    private val host = FakeHost()
    private var preparedRunTypes = mutableListOf<String>()
    private var preparation: RunPreparation = RunPreparation { runType, onReady ->
        preparedRunTypes += runType
        onReady(mapOf("datapack-version" to "7"))
    }

    @BeforeEach
    fun setUp() {
        RunContext.serverName = "d801"
    }

    @AfterEach
    fun reset() {
        RunContext.serverName = "unknown"
    }

    private fun task(type: String, id: String = "t1", player: String? = null, arguments: List<String>? = null, createdAt: String? = "2026-02-01T00:00:00Z") =
        Task(id = id, type = type, targetPlayer = player, arguments = arguments, createdAt = createdAt)

    private fun run(vararg tasks: Task, claims: List<Claim> = emptyList()): FakeTaskStore {
        val store = FakeTaskStore(tasks.toList())
        TaskRunner(store, FakeClaims(claims), { events += it }, host, preparation, serverStart).fetchAndExecuteTasks()
        return store
    }

    @Test
    fun `every task is marked in progress`() {
        val store = run(task("broadcast-message", "a", arguments = listOf("hi")), task("broadcast-message", "b", arguments = listOf("hi")))

        assertEquals(listOf<String?>("a", "b"), store.inProgress)
    }

    @Test
    fun `a task from before the server started is skipped`() {
        run(task("broadcast-message", arguments = listOf("old"), createdAt = "2025-12-31T23:00:00Z"))

        assertEquals(emptyList<String>(), host.broadcasts)
    }

    @Test
    fun `a broadcast sends each message`() {
        run(task("broadcast-message", arguments = listOf("one", "two")))

        assertEquals(listOf("one", "two"), host.broadcasts)
    }

    @Test
    fun `an empty server is stopped`() {
        run(task("shutdown-server-if-empty"))

        assertTrue(host.stopped)
    }

    @Test
    fun `a server with players is not stopped`() {
        host.players = listOf("Ann")

        run(task("shutdown-server-if-empty"))

        assertEquals(false, host.stopped)
    }

    @Test
    fun `a proxy message goes through the target player`() {
        host.knownPlayers = setOf("Ann")

        run(task("bungee-message", player = "Ann", arguments = listOf("ConnectOther", "Ann", "lobby")))

        assertEquals(listOf("Ann" to listOf("ConnectOther", "Ann", "lobby")), host.proxyMessages)
    }

    @Test
    fun `a proxy message to a player who left is not sent and does not stop other tasks`() {
        run(task("bungee-message", "a", player = "Gone"), task("broadcast-message", "b", arguments = listOf("hi")))

        assertEquals(emptyList<Pair<String, List<String>>>(), host.proxyMessages)
        assertEquals(listOf("hi"), host.broadcasts)
    }

    @Test
    fun `preparing for a player reports completion with the preparation's metadata`() {
        val claim = Claim(id = "c1", player = "Ann", metadata = mapOf("slug" to "hungry-hermits", "run-id" to "r1"))

        run(task("prepare-for-player", player = "Ann"), claims = listOf(claim))

        assertEquals(listOf("hungry-hermits"), preparedRunTypes)
        val event = events.single()
        assertEquals("preparation-complete", event.name)
        assertEquals("Ann", event.player)
        assertEquals("d801", event.server)
        assertEquals(mapOf("slug" to "hungry-hermits", "run-id" to "r1", "datapack-version" to "7"), event.metadata)
    }

    @Test
    fun `a world with nothing to prepare reports completion at once`() {
        preparation = NOTHING_TO_PREPARE
        val claim = Claim(id = "c1", player = "Ann", metadata = mapOf("slug" to "hungry-hermits"))

        run(task("prepare-for-player", player = "Ann"), claims = listOf(claim))

        assertEquals(mapOf("slug" to "hungry-hermits"), events.single().metadata)
    }

    @Test
    fun `preparing for a player without a claim reports nothing`() {
        run(task("prepare-for-player", player = "Ann"))

        assertEquals(emptyList<Event>(), events)
    }

    @Test
    fun `preparing without a target player reports nothing`() {
        run(task("prepare-for-player"))

        assertEquals(emptyList<Event>(), events)
    }

    @Test
    fun `an unknown task type does not stop the other tasks`() {
        run(task("unheard-of", "a"), task("broadcast-message", "b", arguments = listOf("hi")))

        assertEquals(listOf("hi"), host.broadcasts)
    }
}
