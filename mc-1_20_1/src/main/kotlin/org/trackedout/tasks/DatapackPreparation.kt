package org.trackedout.tasks

import net.minecraft.server.MinecraftServer
import net.minecraft.util.Identifier
import org.slf4j.LoggerFactory
import org.trackedout.RunContext
import org.trackedout.fs.applyDatapackReplacements
import org.trackedout.fs.enforceEditGamerules
import org.trackedout.fs.executeConsoleCommand
import org.trackedout.fs.reloadServer

private const val DATAPACK_LOADED_EVENT = "datapack-setup-datapack-load"

/** Loads the run type's files into the Decked Out datapack and reloads it. A server without that datapack has nothing to load. */
class DatapackPreparation(private val server: MinecraftServer) : RunPreparation {
    private val logger = LoggerFactory.getLogger("Agronet")

    override fun prepare(runType: String, onReady: (Map<String, String>) -> Unit) {
        if (!hasDeckedOutDatapack()) {
            logger.info("No Decked Out datapack on this server, there is nothing to prepare")
            onReady(emptyMap())
            return
        }

        applyDatapackReplacements(runType)
        server.dataPackManager.names.forEach {
            logger.info("Noting presence of datapack: $it (enabled: ${server.dataPackManager.enabledNames.contains(it)})")
        }

        RunContext.drainEventHandlers(DATAPACK_LOADED_EVENT) // Clear any existing handlers
        RunContext.addEventHandler(DATAPACK_LOADED_EVENT) {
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

            onReady(mapOf("datapack-version" to datapackVersion))
        }

        server.reloadServer()
    }

    // The check is on the function that the preparation relies on rather than on the datapack's file name
    private fun hasDeckedOutDatapack(): Boolean =
        server.commandFunctionManager.getFunction(Identifier("do2", "version")).isPresent
}
