package org.trackedout.run

import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("Agronet")

/** Runs one command as the server console and returns what it printed */
fun interface ConsoleCommands {
    fun execute(command: String): List<String>
}

/**
 * Runs the commands a league's `initRunWithCommands` lists, in order, such as a Brilliance function or `time set`.
 * Call it once per run, after [applyInitRunWithScores], since a command may not be safe to repeat for every player
 * that joins. A failing command is logged and the next one still runs
 */
fun runInitRunWithCommands(initRunWithCommands: List<String>?, console: ConsoleCommands) {
    initRunWithCommands?.forEach { command ->
        try {
            val output = console.execute(command)
            logger.info("Ran '$command' for the start of the run: $output")
        } catch (e: Exception) {
            logger.error("Failed to run initRunWithCommands '$command': ${e.message}", e)
        }
    }
}
