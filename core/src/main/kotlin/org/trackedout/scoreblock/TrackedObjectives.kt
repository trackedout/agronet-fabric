package org.trackedout.scoreblock

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The objectives that are synced to dunga-dunga. They are remembered in a file inside the world, so that they
 * travel with a snapshot and a fork of it.
 */
class TrackedObjectives(private val file: Path) {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val objectives = sortedSetOf<String>().apply { addAll(read()) }

    @Synchronized
    fun all(): Set<String> = objectives.toSet()

    @Synchronized
    fun add(objective: String) {
        if (objectives.add(objective)) {
            write()
        }
    }

    private fun read(): List<String> {
        if (!Files.exists(file)) {
            return emptyList()
        }
        return try {
            Json.decodeFromString(ListSerializer(String.serializer()), Files.readString(file))
        } catch (e: Exception) {
            logger.error("Could not read the tracked objectives from $file, starting with none: ${e.message}")
            emptyList()
        }
    }

    // Written beside the file and moved over it, so that a crash never leaves half a file
    private fun write() {
        Files.createDirectories(file.parent)
        val temporary = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.writeString(temporary, Json.encodeToString(ListSerializer(String.serializer()), objectives.toList()))
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
