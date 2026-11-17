package org.trackedout.rewrite

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** One entry of the Brilliance command block inventory under JSON/command_blocks. */
@Serializable
data class InventoryEntry(
    val coords: List<Int>,
    val type: String = "command_block",
    val command: String = "",
) {
    val x get() = coords[0]
    val y get() = coords[1]
    val z get() = coords[2]
}

object InventoryComparison {
    private val json = Json { ignoreUnknownKeys = true }

    /** Reads a single inventory file, or every json file in a directory. */
    fun load(path: File): List<InventoryEntry> {
        val files = if (path.isDirectory) path.listFiles { f -> f.extension == "json" }.orEmpty().sorted() else listOf(path)
        return files.flatMap { json.decodeFromString<List<InventoryEntry>>(it.readText()) }
    }

    /** Compares the inventory to the blocks scanned in [box]; only blocks in the box can be judged. */
    fun compare(source: String, inventory: List<InventoryEntry>, scanned: List<BlockInfo>, box: BoxBounds): InventoryReport {
        val (inBox, outside) = inventory.partition { box.contains(it.x, it.y, it.z) }
        val scannedByPos = scanned.associateBy { BlockPosition(it.x, it.y, it.z) }
        val inventoryByPos = inBox.associateBy { BlockPosition(it.x, it.y, it.z) }

        return InventoryReport(
            source = source,
            inventoryBlocksInScannedBox = inBox.size,
            inventoryBlocksOutsideBox = outside.size,
            inventoryNotFoundInWorld = inventoryByPos.keys.filter { it !in scannedByPos }.sortedWith(POSITION_ORDER),
            foundButNotInInventory = scannedByPos.keys.filter { it !in inventoryByPos }.sortedWith(POSITION_ORDER),
            commandDiffers = inBox.mapNotNull { entry ->
                val block = scannedByPos[BlockPosition(entry.x, entry.y, entry.z)] ?: return@mapNotNull null
                val differs = normalize(entry.command) != normalize(block.command)
                if (differs) InventoryMismatch(entry.x, entry.y, entry.z, entry.command, block.command) else null
            },
        )
    }

    // The inventory was exported without regard to the optional leading slash
    private fun normalize(command: String) = command.trim().removePrefix("/")

    private val POSITION_ORDER = compareBy<BlockPosition>({ it.x }, { it.y }, { it.z })
}
