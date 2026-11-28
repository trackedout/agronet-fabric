package org.trackedout.audit

import net.minecraft.text.MutableText
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.audit.AuditText.counted
import org.trackedout.audit.AuditText.difference
import org.trackedout.audit.AuditText.displayName
import org.trackedout.audit.AuditText.kindOf
import org.trackedout.audit.AuditText.line
import org.trackedout.audit.AuditText.location

/** What the chat shows for a `card-audit`: one message with a block per problem, readable without the report file. */
class CardAuditChat(
    private val league: String,
    private val scope: String,
    private val result: CardAuditResult,
    private val cardNameOf: (slug: String) -> String,
    private val reportPath: String,
) {
    fun message(): Text {
        val message = Text.empty()
        header(message)
        if (result.clean) {
            line(message, "✔ Every card is in the world exactly as the catalog has it", Formatting.GREEN)
        } else {
            missingCards(message)
            problemCards(message)
            wrongModelData(message)
        }
        message.append(Text.literal("Report: $reportPath").formatted(Formatting.DARK_GRAY))
        return message
    }

    private fun header(message: MutableText) {
        line(message, "Card audit of $league", Formatting.GOLD, Formatting.BOLD)
        line(message, "${result.cardStacks} of ${result.scannedStacks} stacks in $scope are cards", Formatting.GRAY)
    }

    private fun missingCards(message: MutableText) {
        if (result.cardsWithoutStack.isEmpty()) return
        line(message, "✘ In no stack: ${counted(result.cardsWithoutStack.size, "card")}", Formatting.RED, Formatting.BOLD)
        line(message, "    ${result.cardsWithoutStack.joinToString(", ")}", Formatting.RED)
    }

    private fun problemCards(message: MutableText) {
        val problems = result.problemsByCard()
        if (problems.isEmpty()) return
        line(message, "✘ Differ from the catalog: ${counted(problems.size, "card")}", Formatting.RED, Formatting.BOLD)
        problems.forEach { problem -> problemBlock(message, problem) }
    }

    private fun problemBlock(message: MutableText, problem: CardProblem) {
        message.append("\n")
        message.append(Text.literal("  ${displayName(cardNameOf(problem.card))}").formatted(Formatting.YELLOW, Formatting.BOLD))
        line(message, " (${problem.card}), ${counted(problem.stackCount, "stack")}", Formatting.GRAY)
        problem.groups.forEach { group ->
            group.differences.sharedByValue().forEach { difference(message, it, "    ") }
            locations(message, group.locations)
        }
    }

    // Every container gets a marker, one line per kind of container, for example "droppers: [..] [..]"
    private fun locations(message: MutableText, stacks: List<StackLocation>) {
        stacks.byContainer().groupBy { it.container }.forEach { (container, containers) ->
            message.append(Text.literal("    ${counted(containers.size, kindOf(container))}: ").formatted(Formatting.GRAY))
            containers.forEach { message.append(location(it)).append(" ") }
            message.append("\n")
        }
    }

    private fun wrongModelData(message: MutableText) {
        if (result.namedLikeCardWithWrongModelData.isEmpty()) return
        line(message, "✘ Named like a card but not it: ${counted(result.namedLikeCardWithWrongModelData.size, "stack")}", Formatting.RED, Formatting.BOLD)
        result.namedLikeCardWithWrongModelData.groupBy { it.card to it.modelData }.forEach { (cardAndModel, wrong) ->
            val (card, modelData) = cardAndModel
            message.append("\n")
            message.append(Text.literal("  ${displayName(cardNameOf(card))} has model data $modelData").formatted(Formatting.GRAY))
            message.append("\n")
            locations(message, wrong.map { it.location })
        }
    }
}
