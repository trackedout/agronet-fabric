package org.trackedout

import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket
import net.minecraft.server.MinecraftServer
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.Identifier
import org.slf4j.LoggerFactory
import java.time.Instant
import org.trackedout.client.apis.ClaimApi
import org.trackedout.client.apis.TasksApi
import org.trackedout.client.models.Event
import org.trackedout.client.models.Task
import org.trackedout.fs.applyDatapackReplacements
import org.trackedout.fs.enforceEditGamerules
import org.trackedout.fs.executeConsoleCommand
import org.trackedout.fs.reloadServer

class TaskManagement(
    private val serverName: String,
    private val tasksApi: TasksApi,
    private val eventsApi: EventsApiWithContext,
    private val claimApi: ClaimApi,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    fun fetchAndExecuteTasks(server: MinecraftServer) {
        logger.debug("Fetching Tasks from Dunga Dunga")
        val tasks = tasksApi.tasksGet(
            server = serverName,
            limit = 10,
            state = "SCHEDULED",
        ).results!!

        tasks.forEach {
            logger.info("Handling task: $it")
            it.updateState(tasksApi, "IN_PROGRESS")

            if (it.createdAt != null && Instant.parse(it.createdAt).isBefore(RunContext.serverStartTimestamp)) {
                logger.warn("Skipping stale task: type=${it.type}, id=${it.id}, createdAt=${it.createdAt}")
                return@forEach
            }

            try {
                handleTask(it, server)
            } catch (e: Exception) {
                logger.error("Failed to execute task $it")
                e.printStackTrace()
            }
        }
    }

    private fun notifyPreparationComplete(player: String?, metadata: Map<String, String>?) {
        logger.info("Notifying Dunga Dunga that preparation is complete for $player")
        eventsApi.eventsPost(
            Event(
                server = RunContext.serverName,
                name = "preparation-complete",
                player = player,
                metadata = metadata,
            )
        )
    }

    private fun handleTask(task: Task, server: MinecraftServer) {
        when (task.type) {
            "shutdown-server-if-empty" -> {
                val onlinePlayers = server.playerManager.playerList
                    .filter { player -> !player.gameProfile.name.equals("TangoCam", ignoreCase = true) }
                    .toList()

                if (onlinePlayers.isEmpty()) {
                    logger.warn("Shutting down empty server as per dunga-dunga request")
                    if (server.isRunning) {
                        server.stop(false)
                    }
                } else {
                    logger.warn("Server shutdown request ignored as ${onlinePlayers.size} players are online")
                }
            }

            "broadcast-message" -> {
                task.arguments?.forEach { message ->
                    server.overworld.players.forEach { player ->
                        player.sendMessage(Text.literal(message).formatted(Formatting.DARK_AQUA))
                    }
                }
            }

            "prepare-for-player" -> {
                if (!task.targetPlayer.isNullOrBlank()) {

                    claimApi.claimsGet(
                        player = task.targetPlayer,
                        state = "acquired",
                        type = "dungeon",
                        claimant = RunContext.serverName,
                    ).results?.firstOrNull()?.let { claim ->
                        logger.info("Preparing for ${task.targetPlayer} to join the server (claim: ${claim.id})")
                        logger.info("Claim: $claim")

                        claim.metadata?.runType()?.let { runType ->
                            if (!server.hasDeckedOutDatapack()) {
                                logger.info("No Decked Out datapack on this server, there is nothing to prepare for ${task.targetPlayer}")
                                notifyPreparationComplete(task.targetPlayer, claim.metadata)
                                return
                            }

                            applyDatapackReplacements(runType)
                            server.dataPackManager.names.forEach {
                                logger.info("Noting presence of datapack: $it (enabled: ${server.dataPackManager.enabledNames.contains(it)})")
                            }

                            RunContext.drainEventHandlers("datapack-setup-datapack-load") // Clear any existing handlers
                            RunContext.addEventHandler("datapack-setup-datapack-load") {

                                // After datapacks are loaded, get the datapack version, and allow the player to enter the dungeon
                                server.executeConsoleCommand("function do2:version").forEach {
                                    logger.info("[output from 'function do2:version'] $it")
                                }

                                // The datapack load just reset reducedDebugInfo / sendCommandFeedback;
                                // so we revert those configs (unless this is a dungeon instance)
                                server.enforceEditGamerules()
                                val datapackVersionScoreboard = server.scoreboard.getObjective("do2.version")
                                val datapackVersion = server.scoreboard.getPlayerScore("\$dungeon", datapackVersionScoreboard)?.score?.toString() ?: "unknown"
                                logger.info("Datapack version: $datapackVersion")

                                notifyPreparationComplete(task.targetPlayer, claim.metadata.orEmpty().plus("datapack-version" to datapackVersion))
                            }

                            server.reloadServer()
                        } ?: run { logger.error("No run type found for ${task.targetPlayer}! Unable to prepare for them") }

                    } ?: "No claim found for ${task.targetPlayer}! Unable to prepare for them".let { logger.error(it) }

                } else {
                    val message = "Task type is '${task.type}' but does not target a player"
                    logger.warn(message)
                    throw Exception(message)
                }
            }

            "bungee-message" -> {
                if (task.targetPlayer != null) {
                    val targetPlayer = server.overworld.players.find { it.gameProfile.name == task.targetPlayer }
                    if (targetPlayer != null) {
                        targetPlayer.networkHandler.sendPacket(
                            CustomPayloadS2CPacket(
                                Identifier(
                                    "bungeecord", "main"
                                ),
                                bungeeCordMessage(*(task.arguments ?: emptyList()).toTypedArray())
                            )
                        )
                    } else {
                        val message = "Task type is '${task.type}' and targets a player, but the player was not found"
                        logger.warn(message)
                        throw Exception(message)
                    }
                }
            }

            else -> throw Exception("Unknown command type '${task.type}'")
        }
    }
}

// Worlds that do not play Decked Out have no datapack to prepare, so the check is on the function
// that the preparation relies on rather than on the datapack's file name
private fun MinecraftServer.hasDeckedOutDatapack(): Boolean =
    commandFunctionManager.getFunction(Identifier("do2", "version")).isPresent
