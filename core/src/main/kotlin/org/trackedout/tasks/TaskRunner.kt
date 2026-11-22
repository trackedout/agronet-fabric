package org.trackedout.tasks

import org.slf4j.LoggerFactory
import org.trackedout.RunContext
import org.trackedout.client.apis.TasksApi
import org.trackedout.client.models.Event
import org.trackedout.client.models.Task
import org.trackedout.run.ClaimStore
import org.trackedout.runType
import org.trackedout.updateState
import java.time.Instant

private const val SCHEDULED = "SCHEDULED"
private const val IN_PROGRESS = "IN_PROGRESS"
private const val TASKS_PER_POLL = 10

/** The tasks dunga-dunga has scheduled for one server */
interface TaskStore {
    fun scheduledTasksOf(server: String): List<Task>
    fun markInProgress(task: Task)
}

class ApiTaskStore(private val tasksApi: TasksApi) : TaskStore {
    override fun scheduledTasksOf(server: String): List<Task> =
        tasksApi.tasksGet(server = server, limit = TASKS_PER_POLL, state = SCHEDULED).results!!

    override fun markInProgress(task: Task) = task.updateState(tasksApi, IN_PROGRESS)
}

/** What a task can ask of the game server, which each Minecraft version does with its own types */
interface TaskHost {
    /** The players that keep the server from being shut down */
    fun onlinePlayerNames(): List<String>

    fun stopServer()

    fun broadcast(message: String)

    /** Sends a BungeeCord message through [playerName]'s connection. Returns false when the player is not on the server */
    fun sendProxyMessage(playerName: String, arguments: List<String>): Boolean
}

/** Gets the server ready for a run before its player may join */
fun interface RunPreparation {
    /** Prepares for a run of [runType], then calls [onReady] with the metadata to add to the preparation-complete event */
    fun prepare(runType: String, onReady: (extraMetadata: Map<String, String>) -> Unit)
}

/** For a world that has nothing to load for a run */
val NOTHING_TO_PREPARE = RunPreparation { _, onReady -> onReady(emptyMap()) }

/** Runs the tasks dunga-dunga schedules for this server */
class TaskRunner(
    private val tasks: TaskStore,
    private val claims: ClaimStore,
    private val postEvent: (Event) -> Unit,
    private val host: TaskHost,
    private val preparation: RunPreparation,
    private val serverStartedAt: Instant = RunContext.serverStartTimestamp,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    fun fetchAndExecuteTasks() {
        logger.debug("Fetching Tasks from Dunga Dunga")
        tasks.scheduledTasksOf(RunContext.serverName).forEach { task ->
            logger.info("Handling task: $task")
            tasks.markInProgress(task)

            if (task.createdAt != null && Instant.parse(task.createdAt).isBefore(serverStartedAt)) {
                logger.warn("Skipping stale task: type=${task.type}, id=${task.id}, createdAt=${task.createdAt}")
                return@forEach
            }

            try {
                handle(task)
            } catch (e: Exception) {
                logger.error("Failed to execute task $task", e)
            }
        }
    }

    private fun handle(task: Task) {
        when (task.type) {
            "shutdown-server-if-empty" -> shutdownIfEmpty()
            "broadcast-message" -> task.arguments?.forEach(host::broadcast)
            "prepare-for-player" -> prepareForPlayer(requireTargetPlayer(task))
            "bungee-message" -> sendProxyMessage(task)
            else -> throw Exception("Unknown command type '${task.type}'")
        }
    }

    private fun shutdownIfEmpty() {
        val onlinePlayers = host.onlinePlayerNames()
        if (onlinePlayers.isEmpty()) {
            logger.warn("Shutting down empty server as per dunga-dunga request")
            host.stopServer()
        } else {
            logger.warn("Server shutdown request ignored as ${onlinePlayers.size} players are online")
        }
    }

    private fun prepareForPlayer(playerName: String) {
        val claim = claims.acquiredClaimsOf(RunContext.serverName).firstOrNull { it.player == playerName }
        if (claim == null) {
            logger.error("No claim found for $playerName! Unable to prepare for them")
            return
        }
        logger.info("Preparing for $playerName to join the server (claim: ${claim.id})")
        logger.info("Claim: $claim")

        val runType = claim.metadata?.runType()
        if (runType == null) {
            logger.error("No run type found for $playerName! Unable to prepare for them")
            return
        }

        preparation.prepare(runType) { extraMetadata ->
            logger.info("Notifying Dunga Dunga that preparation is complete for $playerName")
            postEvent(
                Event(
                    server = RunContext.serverName,
                    name = "preparation-complete",
                    player = playerName,
                    metadata = claim.metadata.orEmpty() + extraMetadata,
                )
            )
        }
    }

    private fun sendProxyMessage(task: Task) {
        val playerName = task.targetPlayer ?: return
        if (!host.sendProxyMessage(playerName, task.arguments.orEmpty())) {
            val message = "Task type is '${task.type}' and targets a player, but the player was not found"
            logger.warn(message)
            throw Exception(message)
        }
    }

    private fun requireTargetPlayer(task: Task): String {
        if (task.targetPlayer.isNullOrBlank()) {
            val message = "Task type is '${task.type}' but does not target a player"
            logger.warn(message)
            throw Exception(message)
        }
        return task.targetPlayer!!
    }
}
