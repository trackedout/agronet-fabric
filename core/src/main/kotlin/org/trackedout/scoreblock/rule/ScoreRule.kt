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

    /** Takes the `from` score off the score */
    @SerialName("remove-from") REMOVE_FROM("remove-from", needsSource = true),

    /** Multiplies the score by the `from` score */
    @SerialName("multiply") MULTIPLY("multiply", needsSource = true),

    /** Keeps the remainder of dividing the score by the `from` score, as vanilla does. Dividing by 0 changes nothing. */
    @SerialName("modulo") MODULO("modulo", needsSource = true),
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

    /** The player nearest to the block, within [ScoreRule.radius] blocks */
    @SerialName("nearest-player") NEAREST_PLAYER,

    /** The players that a [PlayerSelector] picks */
    @SerialName("selector") SELECTOR,
}

/** A [rule] that makes one change to each of [objectives], see [ScoreRule.sharedObjectives] */
data class SharedObjectives(val rule: ScoreRule, val objectives: List<String>)

/** What makes a block fire */
@Serializable
enum class Trigger {
    /** The signal turns on, which is the default */
    @SerialName("rising") RISING,

    /** The signal turns off */
    @SerialName("falling") FALLING,

    /** The signal turns on and off */
    @SerialName("both") BOTH,

    /** Every tick while the signal is on, so the cooldown is what sets the rate */
    @SerialName("while-powered") WHILE_POWERED,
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
    /** Events stored in dunga-dunga when the block credits someone, which `/log-event` also stores */
    /** Picks the players of the `selector` target */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val selector: PlayerSelector? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val trigger: Trigger = Trigger.RISING,
    /** A signal shorter than this many ticks does not fire the block, which filters the flicker of a clock */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val minPulseTicks: Int = 0,
    /** The block fires at most this many times in a run, 0 for no limit */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val maxFires: Int = 0,
    /** The block credits a player at most this many times in a run, 0 for no limit */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val maxFiresPerPlayer: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val events: List<RuleEvent> = emptyList(),
    /** Chat lines for the players who are credited, with `&` color codes and `{player}` */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val messages: List<String> = emptyList(),
    /** Advancements granted to the players who are credited */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val advancements: List<RuleAdvancement> = emptyList(),
    /** What the block is called in the editor's list, see [displayName] */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val name: String = "",
    /** The version of the rule format, so that an older Agronet can tell it cannot read the rule */
    val version: Int = FORMAT_VERSION,
) {
    /** The first objective the block changes, which names the block when it has no [name] */
    fun defaultName(): String = resolvedEffects().firstOrNull()?.objective.orEmpty()

    /** How the block is listed: its [name], or the first objective it changes */
    fun displayName(): String = name.ifBlank { defaultName() }

    /** True when the block does something other than change scores, so that it needs no objective */
    fun hasOutputs(): Boolean = events.isNotEmpty() || messages.isNotEmpty() || advancements.isNotEmpty()

    /**
     * The changes the block makes. A block that only has outputs, such as an event, makes none, and the rule's own
     * target says who gets them, see [creditTarget].
     */
    fun resolvedEffects(): List<ResolvedEffect> {
        val scoreEffects = when {
            effects.isNotEmpty() -> effects
            objective.isBlank() && hasOutputs() -> emptyList()
            else -> listOf(ScoreEffect(objective, operation, amount))
        }
        return scoreEffects.map { resolve(it) }
    }

    /** Who a block with outputs and no changes credits */
    fun creditTarget(): ResolvedEffect = resolve(ScoreEffect(objective = "unused"))

    private fun resolve(effect: ScoreEffect) = ResolvedEffect(
        effect.objective, effect.operation, effect.amount, effect.from,
        effect.target ?: target, effect.radius ?: radius, effect.holder ?: holder, effect.track ?: track, effect.condition,
        effect.selector ?: selector, effect.also,
    )

    /**
     * The rule as the form shows it: one operation, amount and target for a list of objectives. Null when the effects
     * differ in more than the objective or use `from`, a condition, a selector or `also`, which only JSON can edit.
     * The rule in the result has the effects folded into its own fields, [withObjectives] is the way back.
     */
    fun sharedObjectives(): SharedObjectives? {
        val first = effects.firstOrNull() ?: return SharedObjectives(this, listOf(objective).filter { it.isNotBlank() })
        val alike = effects.all { it.copy(objective = first.objective) == first }
        if (!alike || first.from != null || first.condition != null || first.selector != null || first.also.isNotEmpty()) {
            return null
        }
        val folded = copy(
            objective = first.objective, operation = first.operation, amount = first.amount,
            target = first.target ?: target, radius = first.radius ?: radius, holder = first.holder ?: holder,
            track = first.track ?: track, effects = emptyList(),
        )
        return SharedObjectives(folded, effects.map { it.objective }.distinct())
    }

    /** This rule making its [operation] and [amount] on each of [objectives]. Several objectives become effects. */
    fun withObjectives(objectives: List<String>): ScoreRule =
        if (objectives.size <= 1) {
            copy(objective = objectives.firstOrNull().orEmpty(), effects = emptyList())
        } else {
            copy(objective = objectives.first(), effects = objectives.map { ScoreEffect(it, operation, amount) })
        }

    /** True when the rule does more than the one change, or the same change to several objectives, that the form shows */
    fun hasAdvancedFields(): Boolean =
        sharedObjectives() == null || condition != null || once != Once.NEVER || playerCooldownTicks != 0 || hasOutputs() ||
            trigger != Trigger.RISING || minPulseTicks != 0 || maxFires != 0 || maxFiresPerPlayer != 0 || selector != null

    /** Why the rule cannot be used, or null when it can */
    fun problem(): String? = formatProblem() ?: effectProblem() ?: outputProblem() ?: condition?.problem()

    private fun formatProblem(): String? = when {
        version > FORMAT_VERSION -> "The rule is from a newer Agronet (rule version $version, this one reads up to $FORMAT_VERSION)"
        radius !in 1..MAX_RADIUS -> "The radius must be between 1 and $MAX_RADIUS"
        name.length > RuleNames.MAX_NAME_LENGTH -> "The name must have at most ${RuleNames.MAX_NAME_LENGTH} characters"
        cooldownTicks < 0 -> "The cooldown cannot be negative"
        playerCooldownTicks < 0 -> "The player cooldown cannot be negative"
        minPulseTicks < 0 -> "The minimum pulse cannot be negative"
        maxFires < 0 || maxFiresPerPlayer < 0 -> "The fire limits cannot be negative"
        else -> null
    }

    private fun effectProblem(): String? =
        resolvedEffects().withIndex().firstNotNullOfOrNull { (index, effect) ->
            effect.problem()?.let { if (effects.isEmpty()) it else "Effect ${index + 1}: $it" }
        }

    private fun outputProblem(): String? =
        events.firstNotNullOfOrNull { it.problem() }
            ?: messages.firstNotNullOfOrNull { if (it.isBlank() || it.length > MAX_MESSAGE_LENGTH) "A message must have 1 to $MAX_MESSAGE_LENGTH characters" else null }
            ?: advancements.firstNotNullOfOrNull { it.problem() }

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
            maxFires.takeIf { it > 0 }?.let { "at most $it fires" },
            maxFiresPerPlayer.takeIf { it > 0 }?.let { "at most $it per player" },
            trigger.takeIf { it != Trigger.RISING }?.let { "on ${it.name.lowercase().replace('_', '-')}" },
            minPulseTicks.takeIf { it > 0 }?.let { "signal of $it ticks or more" },
            when (once) {
                Once.NEVER -> null
                Once.PER_RUN -> "once per run"
                Once.PER_PLAYER -> "once per player"
            },
            synced,
        )
        val gate = condition?.let { " only if ${it.describe()}" }.orEmpty()
        val doing = (resolved.map { it.summary() } + outputSummaries()).joinToString("; ")
        return "$doing$gate (${limits.joinToString(", ")})"
    }

    private fun outputSummaries(): List<String> = listOfNotNull(
        events.takeIf { it.isNotEmpty() }?.let { "Log ${it.joinToString { event -> event.name }}" },
        messages.takeIf { it.isNotEmpty() }?.let { "Tell ${it.size} message(s)" },
        advancements.takeIf { it.isNotEmpty() }?.let { "Grant ${it.joinToString { advancement -> advancement.id }}" },
    )

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    /** The rule as JSON that a person can read and edit */
    fun toPrettyJson(): String = PRETTY_JSON.encodeToString(serializer(), this)

    companion object {
        const val DEFAULT_RADIUS = 16
        const val MAX_RADIUS = 128
        const val MAX_MESSAGE_LENGTH = 256

        /** The newest rule format this Agronet reads */
        const val FORMAT_VERSION = 1

        private val logger = LoggerFactory.getLogger("Agronet")
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        private val PRETTY_JSON = Json(JSON) { prettyPrint = true; prettyPrintIndent = "  " }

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
