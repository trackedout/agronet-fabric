package org.trackedout.audit

import kotlinx.serialization.Serializable

/** The stacks of one card that differ from the catalog in the same way, which is one problem to fix. */
data class MismatchGroup(val differences: List<FieldDifference>, val locations: List<StackLocation>)

data class CardProblem(val card: String, val groups: List<MismatchGroup>) {
    val stackCount: Int
        get() = groups.sumOf { it.locations.size }
}

/** The mismatches by card, each with its stacks grouped by what differs, in the order of the card names. */
fun CardAuditResult.problemsByCard(): List<CardProblem> =
    mismatches.groupBy { it.card }.toSortedMap().map { (card, mismatchesOfCard) ->
        CardProblem(
            card = card,
            groups = mismatchesOfCard.groupBy { it.differences }.map { (differences, same) -> MismatchGroup(differences, same.map { it.location }) },
        )
    }

/** A difference of a value that several fields of a card share, such as the colour of the name. */
data class SharedDifference(val paths: List<String>, val expected: String, val actual: String?)

/**
 * Differences with the same expected and actual value come from one cause, for example a wrong colour that
 * the card repeats in its name, its display name and its name format. They are shown as one line.
 */
fun List<FieldDifference>.sharedByValue(): List<SharedDifference> =
    groupBy { it.expected to it.actual }.map { (values, same) ->
        SharedDifference(same.map { it.path }, values.first.unquoted(), values.second?.unquoted())
    }

// The values of the differences are JSON, so a text is in quotes
private fun String.unquoted() = removeSurrounding("\"")

/** A container with the slots that hold the stacks found in it. */
@Serializable
data class ContainerLocation(val container: String, val x: Int, val y: Int, val z: Int, val slots: List<Int>)

/** One entry per container, so the stacks in several slots of one container are one place to go to. */
fun List<StackLocation>.byContainer(): List<ContainerLocation> =
    groupBy { listOf(it.container, it.x, it.y, it.z) }.values.map { inContainer ->
        val first = inContainer.first()
        ContainerLocation(first.container, first.x, first.y, first.z, inContainer.map { it.slot }.sorted())
    }
