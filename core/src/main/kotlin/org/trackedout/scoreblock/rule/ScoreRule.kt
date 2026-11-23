@file:OptIn(ExperimentalSerializationApi::class)

package org.trackedout.scoreblock.rule

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.slf4j.LoggerFactory

@Serializable
enum class ScoreOperation(val jsonName: String, val needsSource: Boolean = false) {
    @SerialName("add") ADD("add"),
    @SerialName("remove") REMOVE("remove"),
    @SerialName("set") SET("set"),

    /** Clears the score. The database stores 0 for it. */
    @SerialName("reset") RESET("reset"),

    /** Keeps the lower of the score and the amount */
    @SerialName("min") MIN("min"),

    /** Keeps the higher of the score and the amount */
    @SerialName("max") MAX("max"),

    /** Sets the score to the `from` score */
    @SerialName("copy") COPY("copy", needsSource = true),

    /** Adds the `from` score to the score */
    @SerialName("add-from") ADD_FROM("add-from", needsSource = true),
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

/** How often a block may credit the same run */
@Serializable
enum class Once {
    @SerialName("never") NEVER,

    /** The block fires once in a run, until a new run starts */
    @SerialName("per-run") PER_RUN,

    /** Every player is credited once in a run, until a new run starts */
    @SerialName("per-player") PER_PLAYER,
}

/**
 * What a score block does when it fires. It is stored as JSON inside the block, so the field names are part of the
 * world format: change them only together with a migration, and give every new field a default so that an older
 * rule reads the same.
 *
 * Without [effects] the rule is one effect, made of [objective], [operation] and [amount]. With them those three are
 * unused, and [target], [radius], [holder] and [track] are what an effect takes when it names none.
 */
@Serializable
data class ScoreRule(
    val objective: String = "",
    val operation: ScoreOperation = ScoreOperation.ADD,
    val amount: Int = 1,
    val target: ScoreTarget = ScoreTarget.CLAIM_OWNER,
    val radius: Int = DEFAULT_RADIUS,
    val holder: String = "",
    val cooldownTicks: Int = 0,
    /** True when the objective is synced to dunga-dunga */
    val track: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val effects: List<ScoreEffect> = emptyList(),
    /** Must hold for a player or holder to be credited by any effect */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("if") val condition: Condition? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val once: Once = Once.NEVER,
    /** The time a player must wait before this block credits them again, 0 for none */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val playerCooldownTicks: Int = 0,
    /** The version of the rule format, so that an older Agronet can tell it cannot read the rule */
    val version: Int = FORMAT_VERSION,
) {
    fun resolvedEffects(): List<ResolvedEffect> =
        effects.ifEmpty { listOf(ScoreEffect(objective, operation, amount)) }.map { effect ->
            ResolvedEffect(
                effect.objective, effect.operation, effect.amount, effect.from,
                effect.target ?: target, effect.radius ?: radius, effect.holder ?: holder, effect.track ?: track, effect.condition,
            )
        }

    /** True when the rule does more than the one change that [objective], [operation] and [amount] describe */
    fun hasAdvancedFields(): Boolean = effects.isNotEmpty() || condition != null || once != Once.NEVER || playerCooldownTicks != 0

    /** Why the rule cannot be used, or null when it can */
    fun problem(): String? = formatProblem() ?: effectProblem() ?: condition?.problem()

    private fun formatProblem(): String? = when {
        version > FORMAT_VERSION -> "The rule is from a newer Agronet (rule version $version, this one reads up to $FORMAT_VERSION)"
        radius !in 1..MAX_RADIUS -> "The radius must be between 1 and $MAX_RADIUS"
        cooldownTicks < 0 -> "The cooldown cannot be negative"
        playerCooldownTicks < 0 -> "The player cooldown cannot be negative"
        else -> null
    }

    private fun effectProblem(): String? =
        resolvedEffects().withIndex().firstNotNullOfOrNull { (index, effect) ->
            effect.problem()?.let { if (effects.isEmpty()) it else "Effect ${index + 1}: $it" }
        }

    /** One line for the person configuring the block */
    fun summary(): String {
        val resolved = resolvedEffects()
        val synced = when {
            resolved.all { it.track } -> "synced to the database"
            resolved.none { it.track } -> "not synced"
            else -> "partly synced"
        }
        val limits = listOfNotNull(
            "cooldown $cooldownTicks ticks",
            playerCooldownTicks.takeIf { it > 0 }?.let { "$it ticks per player" },
            when (once) {
                Once.NEVER -> null
                Once.PER_RUN -> "once per run"
                Once.PER_PLAYER -> "once per player"
            },
            synced,
        )
        val gate = condition?.let { " only if ${it.describe()}" }.orEmpty()
        return "${resolved.joinToString("; ") { it.summary() }}$gate (${limits.joinToString(", ")})"
    }

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        const val DEFAULT_RADIUS = 16
        const val MAX_RADIUS = 128

        /** The newest rule format this Agronet reads */
        const val FORMAT_VERSION = 1

        private val logger = LoggerFactory.getLogger("Agronet")
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

        /** Null when [json] is not a rule, for example the empty value of a block that was never configured */
        fun fromJson(json: String): ScoreRule? =
            try {
                val fields = JSON.parseToJsonElement(json).jsonObject
                if (fields.isEmpty()) null else JSON.decodeFromJsonElement(serializer(), fields).also { warnAboutUnknownFields(fields.keys) }
            } catch (_: Exception) {
                null
            }

        private fun warnAboutUnknownFields(names: Set<String>) {
            val unknown = names - serializer().descriptor.elementNames.toSet()
            if (unknown.isNotEmpty()) {
                logger.warn("A score block rule has fields this Agronet does not know and ignores: $unknown")
            }
        }
    }
}
