package org.trackedout.scoreblock.rule

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A score of [holder], or of whoever is credited when it is null */
@Serializable
data class ScoreSource(val objective: String, val holder: String? = null) {
    fun problem(): String? = RuleNames.objectiveProblem(objective) ?: holder?.let(RuleNames::holderProblem)
}

/**
 * One score change of a score block. What an effect leaves out, it takes from the rule: [target], [radius], [holder]
 * and [track]. Its [condition] is checked when the effect comes up, so it sees what the earlier effects did.
 */
@Serializable
data class ScoreEffect(
    val objective: String,
    val operation: ScoreOperation = ScoreOperation.ADD,
    val amount: Int = 1,
    /** The score that `copy` and `add-from` read */
    val from: ScoreSource? = null,
    val target: ScoreTarget? = null,
    val radius: Int? = null,
    val holder: String? = null,
    val track: Boolean? = null,
    @SerialName("if") val condition: Condition? = null,
    val selector: PlayerSelector? = null,
    /** Named holders, such as `$dungeon`, that get the same change for every holder the effect credits */
    val also: List<String> = emptyList(),
)

/** A [ScoreEffect] with the defaults of its rule filled in */
data class ResolvedEffect(
    val objective: String,
    val operation: ScoreOperation,
    val amount: Int,
    val from: ScoreSource?,
    val target: ScoreTarget,
    val radius: Int,
    val holder: String,
    val track: Boolean,
    val condition: Condition?,
    val selector: PlayerSelector?,
    val also: List<String>,
) {
    fun problem(): String? =
        RuleNames.objectiveProblem(objective)
            ?: radiusProblem()
            ?: holderProblem()
            ?: selectorProblem()
            ?: also.firstNotNullOfOrNull(RuleNames::holderProblem)
            ?: sourceProblem()
            ?: condition?.problem()

    private fun radiusProblem() =
        if (radius in 1..ScoreRule.MAX_RADIUS) null else "The radius must be between 1 and ${ScoreRule.MAX_RADIUS}"

    private fun selectorProblem() = when {
        target == ScoreTarget.SELECTOR && selector == null -> "The selector target needs a selector"
        else -> selector?.problem()
    }

    private fun holderProblem() = if (target == ScoreTarget.HOLDER) RuleNames.holderProblem(holder) else null

    private fun sourceProblem() =
        if (operation.needsSource && from == null) "${operation.jsonName} needs a from score" else from?.problem()

    /** What the effect does, for the person configuring the block */
    fun summary(): String {
        val change = when (operation) {
            ScoreOperation.ADD -> "Add $amount to $objective"
            ScoreOperation.REMOVE -> "Remove $amount from $objective"
            ScoreOperation.SET -> "Set $objective to $amount"
            ScoreOperation.RESET -> "Reset $objective"
            ScoreOperation.MIN -> "Lower $objective to at most $amount"
            ScoreOperation.MAX -> "Raise $objective to at least $amount"
            ScoreOperation.COPY -> "Set $objective to ${from?.objective}"
            ScoreOperation.ADD_FROM -> "Add ${from?.objective} to $objective"
            ScoreOperation.REMOVE_FROM -> "Take ${from?.objective} off $objective"
            ScoreOperation.MULTIPLY -> "Multiply $objective by ${from?.objective}"
            ScoreOperation.MODULO -> "Keep $objective modulo ${from?.objective}"
        }
        val credited = when (target) {
            ScoreTarget.CLAIM_OWNER -> "the claim owner"
            ScoreTarget.RUN_PLAYERS -> "every run player"
            ScoreTarget.NEARBY_PLAYERS -> "players within $radius blocks"
            ScoreTarget.HOLDER -> "the holder $holder"
            ScoreTarget.NEAREST_PLAYER -> "the nearest player within $radius blocks"
            ScoreTarget.SELECTOR -> selector?.describe() ?: "the selected players"
        } + also.joinToString("") { " and $it" }
        val gate = condition?.let { " if ${it.describe()}" }.orEmpty()
        return "$change for $credited$gate"
    }
}
