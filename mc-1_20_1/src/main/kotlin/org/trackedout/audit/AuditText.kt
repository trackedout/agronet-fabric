package org.trackedout.audit

import net.minecraft.text.ClickEvent
import net.minecraft.text.HoverEvent
import net.minecraft.text.MutableText
import net.minecraft.text.Style
import net.minecraft.text.Text
import net.minecraft.text.TextColor
import net.minecraft.util.Formatting

/** The pieces of text the card-audit messages share: differences, teleport markers and counts */
object AuditText {
    private const val MAX_VALUE_LENGTH = 40
    private const val CENTRE = 0.5

    fun difference(message: MutableText, difference: SharedDifference, indent: String) {
        message.append(Text.literal("$indent${difference.paths.joinToString(", ")}: should be ").formatted(Formatting.GRAY))
        message.append(value(difference.expected, Formatting.GREEN))
        message.append(Text.literal(", is ").formatted(Formatting.GRAY))
        message.append(value(difference.actual ?: "missing", Formatting.RED))
        message.append("\n")
    }

    fun location(location: ContainerLocation): MutableText {
        val teleport = "/tp @s ${location.x + CENTRE} ${location.y + 1} ${location.z + CENTRE}"
        val slots = if (location.slots.size == 1) "slot ${location.slots.single()}" else "slots ${location.slots.joinToString(", ")}"
        val style = Style.EMPTY.withFormatting(Formatting.AQUA, Formatting.UNDERLINE)
            .withClickEvent(ClickEvent(ClickEvent.Action.RUN_COMMAND, teleport))
            .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, Text.literal("${kindOf(location.container)}, $slots, click to teleport")))
        return Text.literal("[${location.x} ${location.y} ${location.z}]").setStyle(style)
    }

    fun kindOf(container: String) = container.removePrefix("minecraft:").replace('_', ' ')

    fun counted(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"

    fun line(message: MutableText, text: String, vararg formats: Formatting) {
        message.append(Text.literal(text).formatted(*formats)).append("\n")
    }

    // The catalog names are decorated, for example "✧ Chill Step ✧"
    fun displayName(name: String) = name.trim { !it.isLetterOrDigit() }

    // A colour is drawn in that colour, so the difference can be seen
    private fun value(text: String, fallback: Formatting): MutableText {
        val colour = TextColor.parse(text)
        val style = if (colour != null) Style.EMPTY.withColor(colour) else Style.EMPTY.withFormatting(fallback)
        return Text.literal(shortened(text)).setStyle(style)
    }

    private fun shortened(text: String) = if (text.length > MAX_VALUE_LENGTH) text.take(MAX_VALUE_LENGTH) + "…" else text
}
