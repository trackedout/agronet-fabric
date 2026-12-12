package org.trackedout.audit

import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.audit.AuditText.counted
import org.trackedout.audit.AuditText.displayName
import org.trackedout.audit.AuditText.line

/** What `card-audit fix all` tells the player: how many slots got the catalog's tag, per card, without every container */
class CardFixAllChat(
    private val league: String,
    private val containerCount: Int,
    private val fixedContainers: List<FixedContainer>,
    private val cardNameOf: (slug: String) -> String,
    private val reportPath: String?,
) {
    fun message(): Text {
        val message = Text.empty()
        line(message, "Card fix of ${counted(containerCount, "container")}", Formatting.GOLD, Formatting.BOLD)
        line(message, "against $league, skipping the cubbies", Formatting.GRAY)

        val fixedStacks = fixedContainers.flatMap { it.fixed }
        if (fixedStacks.isEmpty()) {
            message.append(Text.literal("✔ Every card is as the catalog has it, nothing changed").formatted(Formatting.GREEN))
            return message
        }
        line(message, "✔ Fixed: ${counted(fixedStacks.size, "slot")} in ${counted(fixedContainers.size, "container")}", Formatting.GREEN, Formatting.BOLD)
        fixedStacks.groupingBy { it.card }.eachCount().toSortedMap().forEach { (card, slots) ->
            line(message, "  ${displayName(cardNameOf(card))} ($card): ${counted(slots, "slot")}", Formatting.YELLOW)
        }
        reportPath?.let { message.append(Text.literal("Old tags and locations: $it").formatted(Formatting.DARK_GRAY)) }
        return message
    }
}
