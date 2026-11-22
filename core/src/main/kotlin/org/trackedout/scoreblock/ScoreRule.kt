package org.trackedout.scoreblock

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class ScoreOperation {
    @SerialName("add") ADD,
    @SerialName("remove") REMOVE,
    @SerialName("set") SET,
}

/** Who a score block credits when it fires. A redstone signal has no activating player, so the block has to say. */
@Serializable
enum class ScoreTarget {
    /** The player who queued the run, which is the default */
    @SerialName("claim-owner") CLAIM_OWNER,

    /** The owner and everyone in their party */
    @SerialName("run-players") RUN_PLAYERS,

    /** Players within [ScoreRule.radius] blocks of the score block */
    @SerialName("nearby-players") NEARBY_PLAYERS,

    /** A named holder such as `$game`, for team and whole-game totals */
    @SerialName("holder") HOLDER,
}

/**
 * What a score block does when it fires. It is stored as JSON inside the block, so the field names are part of the
 * world format: change them only together with a migration.
 */
@Serializable
data class ScoreRule(
    val objective: String,
    val operation: ScoreOperation = ScoreOperation.ADD,
    val amount: Int = 1,
    val target: ScoreTarget = ScoreTarget.CLAIM_OWNER,
    val radius: Int = DEFAULT_RADIUS,
    val holder: String = "",
    val cooldownTicks: Int = 0,
    /** True when the objective is synced to dunga-dunga */
    val track: Boolean = true,
) {
    /** Why the rule cannot be used, or null when it can */
    fun problem(): String? = when {
        !OBJECTIVE_NAME.matches(objective) -> "The objective must be 1 to $MAX_NAME_LENGTH letters, digits, or . _ + -"
        radius !in 1..MAX_RADIUS -> "The radius must be between 1 and $MAX_RADIUS"
        cooldownTicks < 0 -> "The cooldown cannot be negative"
        target == ScoreTarget.HOLDER && !HOLDER_NAME.matches(holder) -> "The holder must be 1 to $MAX_NAME_LENGTH letters, digits, or $ . _ + -"
        else -> null
    }

    /** One line for the person configuring the block */
    fun summary(): String {
        val change = when (operation) {
            ScoreOperation.ADD -> "Add $amount to $objective"
            ScoreOperation.REMOVE -> "Remove $amount from $objective"
            ScoreOperation.SET -> "Set $objective to $amount"
        }
        val credited = when (target) {
            ScoreTarget.CLAIM_OWNER -> "the claim owner"
            ScoreTarget.RUN_PLAYERS -> "every run player"
            ScoreTarget.NEARBY_PLAYERS -> "players within $radius blocks"
            ScoreTarget.HOLDER -> "the holder $holder"
        }
        val synced = if (track) "synced to the database" else "not synced"
        return "$change for $credited (cooldown $cooldownTicks ticks, $synced)"
    }

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        const val DEFAULT_RADIUS = 16
        const val MAX_RADIUS = 128
        private const val MAX_NAME_LENGTH = 64
        private val OBJECTIVE_NAME = Regex("^[A-Za-z0-9_.+-]{1,$MAX_NAME_LENGTH}$")
        private val HOLDER_NAME = Regex("^[A-Za-z0-9_.+$-]{1,$MAX_NAME_LENGTH}$")
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Null when [json] is not a rule, for example the empty value of a block that was never configured */
        fun fromJson(json: String): ScoreRule? =
            try {
                JSON.decodeFromString(serializer(), json)
            } catch (_: Exception) {
                null
            }
    }
}
