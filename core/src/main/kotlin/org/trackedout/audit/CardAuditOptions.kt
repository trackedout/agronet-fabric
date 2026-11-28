package org.trackedout.audit

import org.trackedout.rewrite.BoxBounds
import org.trackedout.rewrite.RewriteOptions

/** The hoppers and hopper minecarts of the [box] are checked, or every container with [allContainers], set by `card-audit all`. */
data class CardAuditOptions(
    val box: BoxBounds = BoxBounds.DUNGEON,
    val league: String? = null,
    val allContainers: Boolean = false,
) {
    companion object {
        const val BOX = "box"
        const val LEAGUE = "league"

        /** Parses space separated options: `box=x1,y1,z1,x2,y2,z2 league=<slug>`. */
        fun parse(text: String?): CardAuditOptions {
            var options = CardAuditOptions()
            text.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { token ->
                val (key, value) = token.split("=", limit = 2).let { it[0] to it.getOrNull(1) }
                options = when {
                    key == BOX && value != null -> options.copy(box = RewriteOptions.parseBox(value))
                    key == LEAGUE && !value.isNullOrEmpty() -> options.copy(league = value)
                    else -> throw IllegalArgumentException("Unknown option: $token")
                }
            }
            return options
        }
    }
}
