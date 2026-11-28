package org.trackedout.audit

import net.minecraft.text.MutableText
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.audit.AuditText.difference
import org.trackedout.audit.AuditText.displayName
import org.trackedout.audit.AuditText.kindOf
import org.trackedout.audit.AuditText.line
import org.trackedout.audit.AuditText.location

/** What `card-audit fix` tells the player: which slots of the container got the catalog's tag, and what was wrong */
class CardFixChat(
    private val league: String,
    private val containers: List<FixedContainer>,
    private val cardNameOf: (slug: String) -> String,
    private val reportPath: String?,
) {
    fun message(): Text {
        val message = Text.empty()
        message.append(Text.literal("Card fix of ${kindOf(containers.first().container.container)} ").formatted(Formatting.GOLD, Formatting.BOLD))
        containers.forEach { message.append(location(it.container)).append(" ") }
        line(message, "against $league", Formatting.GRAY)

        val fixedCount = containers.sumOf { it.fixed.size }
        if (fixedCount == 0) {
            message.append(Text.literal("✔ Every card in it is as the catalog has it, nothing changed").formatted(Formatting.GREEN))
            return message
        }
        line(message, "✔ Fixed: ${AuditText.counted(fixedCount, "slot")}", Formatting.GREEN, Formatting.BOLD)
        containers.forEach { fixedContainer -> fixedStacks(message, fixedContainer) }
        reportPath?.let { message.append(Text.literal("\nOld tags: $it").formatted(Formatting.DARK_GRAY)) }
        return message
    }

    private fun fixedStacks(message: MutableText, fixedContainer: FixedContainer) {
        val where = fixedContainer.container
        // Only a double chest has two halves, which then need telling apart
        val half = if (containers.size > 1) " of the half at ${where.x} ${where.y} ${where.z}" else ""
        fixedContainer.fixed.forEach { stack ->
            message.append("\n")
            line(message, "  ${displayName(cardNameOf(stack.card))} (${stack.card}), slot ${stack.slot}$half", Formatting.YELLOW)
            stack.differences.sharedByValue().forEach { difference(message, it, "    was: ") }
        }
    }
}
