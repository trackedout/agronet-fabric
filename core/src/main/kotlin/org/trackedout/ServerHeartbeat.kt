package org.trackedout

import org.slf4j.LoggerFactory
import org.trackedout.client.models.Event
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Tells dunga-dunga that this server is up and who is on it. The API uses `server-online` to track which dungeons are
 * available and when an empty one can be shut down, and `player-seen` to know where a player is.
 */
class ServerHeartbeat(
    private val postEvent: (Event) -> Unit,
    private val async: AsyncRunner,
    private val roster: PlayerRoster,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    fun sendServerOnline(activePlayers: List<String>) = async.run {
        try {
            logger.info("Sending server-online event (with player count: ${activePlayers.size})")
            postEvent(
                serverEvent("server-online", activePlayers.size, mapOf("dungeon-type" to RunContext.dungeonType))
            )
        } catch (e: Exception) {
            logger.error("Failed to send 'server-online' event: ${e.message}")
        }
    }

    fun sendPlayerSeen(playerName: String) = async.run {
        try {
            postEvent(
                Event(name = "player-seen", player = playerName, server = RunContext.serverName, x = 0.0, y = 0.0, z = 0.0, count = 1)
            )
        } catch (e: Exception) {
            logger.error("Failed to send 'player-seen' event: ${e.message}")
        }
    }

    /** Runs on the calling thread, because the server is about to stop */
    fun sendServerClosing() {
        try {
            postEvent(serverEvent("server-closing", 1))
        } catch (e: Exception) {
            logger.error("Failed to send 'server-closing' event: ${e.message}")
        }
    }

    /** A player joined: report the player count including them, and who is on the server */
    fun onPlayerJoined(activePlayers: List<String>) {
        sendServerOnline(activePlayers)
        roster.all.forEach(::sendPlayerSeen)
    }

    fun start(scheduler: ScheduledExecutorService) {
        sendServerOnline(roster.active)
        scheduler.scheduleAtFixedRate({
            sendServerOnline(roster.active)
            roster.active.forEach(::sendPlayerSeen)
        }, FIRST_BEAT_DELAY_SECONDS, BEAT_INTERVAL_SECONDS, TimeUnit.SECONDS)
    }

    private fun serverEvent(name: String, count: Int, metadata: Map<String, String>? = null) =
        Event(name = name, player = "server", x = 0.0, y = 0.0, z = 0.0, count = count, metadata = metadata)

    private companion object {
        const val FIRST_BEAT_DELAY_SECONDS = 5L
        const val BEAT_INTERVAL_SECONDS = 15L
    }
}
