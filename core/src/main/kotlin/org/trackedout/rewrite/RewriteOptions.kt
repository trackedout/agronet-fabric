package org.trackedout.rewrite

import kotlin.math.max
import kotlin.math.min

data class BoxBounds(val x1: Int, val y1: Int, val z1: Int, val x2: Int, val y2: Int, val z2: Int) {
    val minX = min(x1, x2)
    val maxX = max(x1, x2)
    val minY = min(y1, y2)
    val maxY = max(y1, y2)
    val minZ = min(z1, z2)
    val maxZ = max(z1, z2)

    fun contains(x: Int, y: Int, z: Int) = x in minX..maxX && y in minY..maxY && z in minZ..maxZ

    fun report() = ReportBox(BlockPosition(minX, minY, minZ), BlockPosition(maxX, maxY, maxZ))

    companion object {
        // Covers the dungeon world's command blocks (inventory spans x -662..-452, y -60..149, z 1831..2054)
        val DUNGEON = BoxBounds(-700, -64, 1800, -420, 160, 2080)
    }
}

data class RewriteOptions(
    val box: BoxBounds = BoxBounds.DUNGEON,
    val includeMinecarts: Boolean = false,
    val inventoryPath: String? = null,
    val rulesPath: String? = null,
    val league: String? = null,
) {
    companion object {
        /** Parses space separated options: `box=x1,y1,z1,x2,y2,z2 minecarts inventory=<path> rules=<path> league=<slug>`. */
        fun parse(text: String?): RewriteOptions {
            var options = RewriteOptions()
            text.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { token ->
                val (key, value) = token.split("=", limit = 2).let { it[0] to it.getOrNull(1) }
                options = when {
                    key == "minecarts" && value == null -> options.copy(includeMinecarts = true)
                    key == "box" && value != null -> options.copy(box = parseBox(value))
                    key == "inventory" && !value.isNullOrEmpty() -> options.copy(inventoryPath = value)
                    key == "rules" && !value.isNullOrEmpty() -> options.copy(rulesPath = value)
                    key == "league" && !value.isNullOrEmpty() -> options.copy(league = value)
                    else -> throw IllegalArgumentException("Unknown option: $token")
                }
            }
            return options
        }

        internal fun parseBox(value: String): BoxBounds {
            val numbers = value.split(",").map { it.toIntOrNull() }
            require(numbers.size == 6 && numbers.all { it != null }) { "box needs six integers: x1,y1,z1,x2,y2,z2" }
            val (x1, y1, z1, x2, y2, z2) = numbers.map { it!! }
            return BoxBounds(x1, y1, z1, x2, y2, z2)
        }
    }
}

private operator fun <T> List<T>.component6(): T = this[5]
