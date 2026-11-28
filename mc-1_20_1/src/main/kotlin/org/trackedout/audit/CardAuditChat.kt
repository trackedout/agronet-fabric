package org.trackedout.audit

import net.minecraft.text.ClickEvent
import net.minecraft.text.HoverEvent
import net.minecraft.text.MutableText
import net.minecraft.text.Style
import net.minecraft.text.Text
import net.minecraft.text.TextColor
import net.minecraft.util.Formatting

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
        problems.take(MAX_CARDS).forEach { problem -> problemBlock(message, problem) }
        more(message, problems.size - MAX_CARDS, "cards")
    }

    private fun problemBlock(message: MutableText, problem: CardProblem) {
        message.append(Text.literal("  ${displayName(problem.card)}").formatted(Formatting.YELLOW, Formatting.BOLD))
        line(message, " (${problem.card}), ${counted(problem.stackCount, "stack")}", Formatting.GRAY)
        problem.groups.take(MAX_GROUPS).forEach { group ->
            group.differences.sharedByValue().take(MAX_FIELDS).forEach { difference(message, it) }
            locations(message, group.locations)
        }
        more(message, problem.groups.size - MAX_GROUPS, "ways to differ", indent = "    ")
    }

    private fun difference(message: MutableText, difference: SharedDifference) {
        val others = if (difference.paths.size > 1) " (+${difference.paths.size - 1} more fields)" else ""
        message.append(Text.literal("    ${difference.paths.first()}$others: should be ").formatted(Formatting.GRAY))
        message.append(value(difference.expected, Formatting.GREEN))
        message.append(Text.literal(", is ").formatted(Formatting.GRAY))
        message.append(value(difference.actual ?: "missing", Formatting.RED))
        message.append("\n")
    }

    // A colour is drawn in that colour, so the difference can be seen
    private fun value(text: String, fallback: Formatting): MutableText {
        val colour = TextColor.parse(text)
        val style = if (colour != null) Style.EMPTY.withColor(colour) else Style.EMPTY.withFormatting(fallback)
        return Text.literal(shortened(text)).setStyle(style)
    }

    private fun shortened(text: String) = if (text.length > MAX_VALUE_LENGTH) text.take(MAX_VALUE_LENGTH) + "…" else text

    private fun counted(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"

    private fun locations(message: MutableText, locations: List<StackLocation>) {
        message.append(Text.literal("    at ").formatted(Formatting.GRAY))
        locations.take(MAX_LOCATIONS).forEach { message.append(location(it)).append(" ") }
        if (locations.size > MAX_LOCATIONS) {
            message.append(Text.literal("+${locations.size - MAX_LOCATIONS} more").formatted(Formatting.GRAY))
        }
        message.append("\n")
    }

    private fun location(location: StackLocation): MutableText {
        val teleport = "/tp @s ${location.x + CENTRE} ${location.y + 1} ${location.z + CENTRE}"
        val style = Style.EMPTY.withFormatting(Formatting.AQUA, Formatting.UNDERLINE)
            .withClickEvent(ClickEvent(ClickEvent.Action.RUN_COMMAND, teleport))
            .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, Text.literal("${location.container.removePrefix("minecraft:")}, slot ${location.slot}, click to teleport")))
        return Text.literal("[${location.x} ${location.y} ${location.z}]").setStyle(style)
    }

    private fun wrongModelData(message: MutableText) {
        if (result.namedLikeCardWithWrongModelData.isEmpty()) return
        line(message, "✘ Named like a card but not it: ${counted(result.namedLikeCardWithWrongModelData.size, "stack")}", Formatting.RED, Formatting.BOLD)
        result.namedLikeCardWithWrongModelData.take(MAX_LOCATIONS).forEach { wrong ->
            message.append(Text.literal("  ${displayName(wrong.card)} has model data ${wrong.modelData}, at ").formatted(Formatting.GRAY))
            message.append(location(wrong.location))
            message.append("\n")
        }
        more(message, result.namedLikeCardWithWrongModelData.size - MAX_LOCATIONS, "stacks")
    }

    private fun more(message: MutableText, count: Int, what: String, indent: String = "  ") {
        if (count > 0) line(message, "$indent… and $count more $what, see the report", Formatting.GRAY)
    }

    private fun line(message: MutableText, text: String, vararg formats: Formatting) {
        message.append(Text.literal(text).formatted(*formats)).append("\n")
    }

    // The catalog names are decorated, for example "✧ Chill Step ✧"
    private fun displayName(slug: String) = cardNameOf(slug).trim { !it.isLetterOrDigit() }

    private companion object {
        const val MAX_CARDS = 8
        const val MAX_GROUPS = 3
        const val MAX_FIELDS = 3
        const val MAX_LOCATIONS = 4
        const val MAX_VALUE_LENGTH = 40
        const val CENTRE = 0.5
    }
}
