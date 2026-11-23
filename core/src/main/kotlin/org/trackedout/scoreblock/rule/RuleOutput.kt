package org.trackedout.scoreblock.rule

import kotlinx.serialization.Serializable

private const val MAX_METADATA_LENGTH = 128
private val ADVANCEMENT_ID = Regex("^[a-z0-9_.-]+:[a-z0-9_./-]+$")

/**
 * An event that a score block stores in dunga-dunga, as `/log-event` does. With [perPlayer] the block stores one
 * for each player it credits, otherwise one for the block, for the player "@" as a command block has it. A block that
 * credits only named holders, such as `$game`, stores the one for the block. [metadata] is added to the event.
 */
@Serializable
data class RuleEvent(
    val name: String,
    val count: Int = 1,
    val perPlayer: Boolean = true,
    val metadata: Map<String, String> = emptyMap(),
) {
    fun problem(): String? = when {
        RuleNames.eventProblem(name) != null -> RuleNames.eventProblem(name)
        count < 1 -> "The count of an event must be at least 1"
        metadata.any { (key, value) -> key.isBlank() || key.length > MAX_METADATA_LENGTH || value.length > MAX_METADATA_LENGTH } ->
            "An event's metadata needs keys and values of up to $MAX_METADATA_LENGTH characters"
        else -> null
    }
}

/** An advancement that a score block grants. Without [criterion] it grants all the criteria that are left. */
@Serializable
data class RuleAdvancement(val id: String, val criterion: String? = null) {
    fun problem(): String? =
        if (ADVANCEMENT_ID.matches(id)) null else "An advancement must be named like namespace:path, not '$id'"
}
