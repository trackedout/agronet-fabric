package org.trackedout.commands

import net.minecraft.server.MinecraftServer
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Where the commands that write a report put it: `agronet-reports/<prefix>-<timestamp>.json` in the server directory. */
object ReportFiles {
    const val DIRECTORY = "agronet-reports"
    private val TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    fun next(server: MinecraftServer, prefix: String): File {
        val timestamp = TIMESTAMP_FORMAT.format(Instant.now())
        val directory = File(server.runDirectory, DIRECTORY)
        return generateSequence(0) { it + 1 }
            .map { File(directory, "$prefix-$timestamp${if (it == 0) "" else "-$it"}.json") }
            .first { !it.exists() }
            .canonicalFile
    }
}
