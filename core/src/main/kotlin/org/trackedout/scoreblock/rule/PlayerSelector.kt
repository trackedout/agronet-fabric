package org.trackedout.scoreblock.rule

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** In what order a [PlayerSelector] takes players, before it applies its limit */
@Serializable
enum class SelectorSort {
    @SerialName("nearest") NEAREST,
    @SerialName("furthest") FURTHEST,
    @SerialName("random") RANDOM,
}

/**
 * Picks the online players a block credits. It has the filters of vanilla's `@a[...]` that the datapack uses, and no
 * selector syntax to parse. Every filter is optional, so an empty selector is every online player.
 */
@Serializable
data class PlayerSelector(
    val tag: String? = null,
    val notTag: String? = null,
    val team: String? = null,
    val notTeam: String? = null,
    /** Only players within this many blocks of the score block */
    val radius: Int? = null,
    val limit: Int? = null,
    val sort: SelectorSort = SelectorSort.NEAREST,
) {
    fun problem(): String? = when {
        listOfNotNull(tag, notTag, team, notTeam).any { it.isBlank() } -> "A selector needs a name for its tag and team filters"
        radius != null && radius !in 1..ScoreRule.MAX_RADIUS -> "The radius of a selector must be between 1 and ${ScoreRule.MAX_RADIUS}"
        limit != null && limit < 1 -> "The limit of a selector must be at least 1"
        else -> null
    }

    fun describe(): String {
        val filters = listOfNotNull(
            tag?.let { "tag $it" }, notTag?.let { "not tag $it" }, team?.let { "team $it" }, notTeam?.let { "not team $it" },
            radius?.let { "within $it blocks" }, limit?.let { "$sort $it".lowercase() },
        )
        return "players" + if (filters.isEmpty()) "" else " (${filters.joinToString(", ")})"
    }
}
