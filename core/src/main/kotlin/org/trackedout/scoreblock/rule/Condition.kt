package org.trackedout.scoreblock.rule

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val MAX_NESTING = 8
private const val NESTED_TOO_DEEP = "The conditions are nested too deeply"

/** How a condition compares two numbers */
@Serializable
enum class Comparison(val symbol: String) {
    @SerialName("=") EQUAL("="),
    @SerialName("!=") NOT_EQUAL("!="),
    @SerialName("<") LESS("<"),
    @SerialName("<=") LESS_OR_EQUAL("<="),
    @SerialName(">") GREATER(">"),
    @SerialName(">=") GREATER_OR_EQUAL(">=");

    fun test(left: Int, right: Int): Boolean = when (this) {
        EQUAL -> left == right
        NOT_EQUAL -> left != right
        LESS -> left < right
        LESS_OR_EQUAL -> left <= right
        GREATER -> left > right
        GREATER_OR_EQUAL -> left >= right
    }
}

/** The state of the game that a [Condition] can ask about */
@Serializable
enum class GameFlag {
    @SerialName("started") STARTED,
    @SerialName("ended") ENDED,
    @SerialName("won") WON,
}

/** Whether a [Condition] asks about the block, or about the player it is checking */
@Serializable
enum class FiredScope {
    @SerialName("block") BLOCK,
    @SerialName("player") PLAYER,
}

/** What conditions can look at. The engine provides it, so that a condition needs no Minecraft types. */
interface ConditionEnvironment {
    /** A score that is not set counts as 0, as it does for vanilla's `matches` */
    fun scoreOf(holder: String, objective: String): Int

    fun hasTag(player: String, tag: String): Boolean

    fun isOnTeam(player: String, team: String): Boolean

    fun isGameFlagSet(flag: GameFlag): Boolean

    /** The league of the run, null without a run */
    fun league(): String?

    /** Whether the block, or [player], already fired it in this run */
    fun hasFired(scope: FiredScope, player: String): Boolean
}

/**
 * Something that must be true before a score block changes a score. A condition is checked for each player or holder
 * that would be credited, the subject, so one that reads the subject's score, tag or team filters who is credited.
 * Its JSON has a `type`. The names are part of the world format.
 */
@Serializable
sealed interface Condition {
    /** Null when the condition holds for [subject], otherwise what did not hold */
    fun failure(subject: String, environment: ConditionEnvironment): String?

    /** Why the condition cannot be used, or null when it can */
    fun problem(depth: Int = 0): String?

    /** The condition in words, for the person configuring the block */
    fun describe(): String

    fun holds(subject: String, environment: ConditionEnvironment): Boolean = failure(subject, environment) == null
}

/** A score of the subject, or of [holder], compared with a number */
@Serializable
@SerialName("score")
data class ScoreIs(
    val objective: String,
    val op: Comparison,
    val value: Int,
    val holder: String? = null,
) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? {
        val whose = holder ?: subject
        val actual = environment.scoreOf(whose, objective)
        return if (op.test(actual, value)) null else "$objective of $whose is $actual, it must be ${op.symbol} $value"
    }

    override fun problem(depth: Int) = RuleNames.objectiveProblem(objective) ?: holder?.let(RuleNames::holderProblem)

    override fun describe() = "${possessive(holder)} $objective ${op.symbol} $value"
}

/** A score of the subject, or of [holder], compared with a score of [other] */
@Serializable
@SerialName("score-vs-score")
data class ScoreComparedWithScore(
    val objective: String,
    val op: Comparison,
    val other: ScoreSource,
    val holder: String? = null,
) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? {
        val leftHolder = holder ?: subject
        val rightHolder = other.holder ?: subject
        val left = environment.scoreOf(leftHolder, objective)
        val right = environment.scoreOf(rightHolder, other.objective)
        return if (op.test(left, right)) null else "$objective of $leftHolder is $left, it must be ${op.symbol} ${other.objective} of $rightHolder ($right)"
    }

    override fun problem(depth: Int) = RuleNames.objectiveProblem(objective) ?: holder?.let(RuleNames::holderProblem) ?: other.problem()

    override fun describe() = "${possessive(holder)} $objective ${op.symbol} ${possessive(other.holder)} ${other.objective}"
}

/** The subject has the tag, or does not when [present] is false. Only online players have tags. */
@Serializable
@SerialName("tag")
data class HasTag(val tag: String, val present: Boolean = true) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        if (environment.hasTag(subject, tag) == present) null else "$subject ${if (present) "does not have" else "has"} the tag $tag"

    override fun problem(depth: Int) = if (tag.isBlank()) "A tag condition needs a tag" else null

    override fun describe() = if (present) "has the tag $tag" else "does not have the tag $tag"
}

/** The subject is on the team, or is not when [member] is false */
@Serializable
@SerialName("team")
data class OnTeam(val team: String, val member: Boolean = true) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        if (environment.isOnTeam(subject, team) == member) null else "$subject is ${if (member) "not " else ""}on the team $team"

    override fun problem(depth: Int) = if (team.isBlank()) "A team condition needs a team" else null

    override fun describe() = if (member) "is on the team $team" else "is not on the team $team"
}

/** The game has started, ended or been won, or has not when [expected] is false */
@Serializable
@SerialName("game-state")
data class GameIs(val state: GameFlag, val expected: Boolean = true) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        if (environment.isGameFlagSet(state) == expected) null else "the game has ${if (expected) "not " else ""}${state.name.lowercase()}"

    override fun problem(depth: Int): String? = null

    override fun describe() = "the game has ${if (expected) "" else "not "}${state.name.lowercase()}"
}

/** The run is in [league] */
@Serializable
@SerialName("run-type")
data class RunIs(val league: String) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        if (environment.league() == league) null else "the run is in ${environment.league() ?: "no league"}, not $league"

    override fun problem(depth: Int) = if (league.isBlank()) "A run-type condition needs a league" else null

    override fun describe() = "the run is in $league"
}

/** The block, or the subject, already fired in this run (or has not, when [expected] is false) */
@Serializable
@SerialName("fired")
data class AlreadyFired(val scope: FiredScope = FiredScope.BLOCK, val expected: Boolean = true) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        if (environment.hasFired(scope, subject) == expected) null else "${who(subject)} ${if (expected) "has not" else "already"} fired in this run"

    override fun problem(depth: Int): String? = null

    override fun describe() = "${if (scope == FiredScope.BLOCK) "the block" else "the player"} ${if (expected) "already fired" else "has not fired"}"

    private fun who(subject: String) = if (scope == FiredScope.BLOCK) "the block" else subject
}

/** Every one of [conditions] holds */
@Serializable
@SerialName("all")
data class AllOf(val conditions: List<Condition>) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        conditions.firstNotNullOfOrNull { it.failure(subject, environment) }

    override fun problem(depth: Int) = listProblem("all", conditions, depth)

    override fun describe() = conditions.joinToString(" and ", "(", ")") { it.describe() }
}

/** At least one of [conditions] holds */
@Serializable
@SerialName("any")
data class AnyOf(val conditions: List<Condition>) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? {
        val failures = conditions.map { it.failure(subject, environment) }
        return if (failures.any { it == null }) null else "none of these hold: ${failures.joinToString("; ")}"
    }

    override fun problem(depth: Int) = listProblem("any", conditions, depth)

    override fun describe() = conditions.joinToString(" or ", "(", ")") { it.describe() }
}

/** [condition] does not hold */
@Serializable
@SerialName("not")
data class Not(val condition: Condition) : Condition {
    override fun failure(subject: String, environment: ConditionEnvironment): String? =
        if (condition.holds(subject, environment)) "it must not hold that ${condition.describe()}" else null

    override fun problem(depth: Int) = if (depth >= MAX_NESTING) NESTED_TOO_DEEP else condition.problem(depth + 1)

    override fun describe() = "not ${condition.describe()}"
}

private fun listProblem(name: String, conditions: List<Condition>, depth: Int): String? = when {
    conditions.isEmpty() -> "An $name condition needs at least one condition"
    depth >= MAX_NESTING -> NESTED_TOO_DEEP
    else -> conditions.firstNotNullOfOrNull { it.problem(depth + 1) }
}

private fun possessive(holder: String?) = holder?.let { "$it's" } ?: "the player's"
