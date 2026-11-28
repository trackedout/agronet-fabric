package org.trackedout.audit

import org.trackedout.rewrite.BoxBounds
import org.trackedout.rewrite.RewriteOptions

/** The hoppers and hopper minecarts of the [box] are checked, or every container with [allContainers]. */
data class CardAuditOptions(
    val box: BoxBounds = BoxBounds.DUNGEON,
    val league: String? = null,
    val allContainers: Boolean = false,
) {
    companion object {
        /** Parses space separated options: `box=x1,y1,z1,x2,y2,z2 league=<slug> all`. */
        fun parse(text: String?): CardAuditOptions {
            var options = CardAuditOptions()
            text.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { token ->
                val (key, value) = token.split("=", limit = 2).let { it[0] to it.getOrNull(1) }
                options = when {
                    key == "all" && value == null -> options.copy(allContainers = true)
                    key == "box" && value != null -> options.copy(box = RewriteOptions.parseBox(value))
                    key == "league" && !value.isNullOrEmpty() -> options.copy(league = value)
                    else -> throw IllegalArgumentException("Unknown option: $token")
                }
            }
            return options
        }
    }
}
