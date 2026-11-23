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

    // What made each objective tracked since the server started, to find out why one is. It is not stored.
    private val origins = mutableMapOf<String, MutableSet<String>>()

    @Synchronized
    fun all(): Set<String> = objectives.toSet()

    /** The blocks that made each objective tracked since the server started. An objective from the file has none. */
    @Synchronized
    fun originsOf(objective: String): Set<String> = origins[objective]?.toSet() ?: emptySet()

    /** [origin] says what asked for it, for example a block's position */
    @Synchronized
    fun add(objective: String, origin: String = "") {
        if (origin.isNotEmpty()) {
            origins.getOrPut(objective) { sortedSetOf() } += origin
        }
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
