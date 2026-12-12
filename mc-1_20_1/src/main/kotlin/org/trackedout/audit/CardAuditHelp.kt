package org.trackedout.audit

import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.minecraft.text.ClickEvent
import net.minecraft.text.HoverEvent
import net.minecraft.text.MutableText
import net.minecraft.text.Style
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.rewrite.BoxBounds
import java.util.concurrent.CompletableFuture

/** What `/card-audit` shows on its own: what each subcommand and option does, with clickable commands */
object CardAuditHelp {
    const val COMMAND = "card-audit"
    const val HOPPERS = "hoppers"
    const val ALL = "all"
    const val FIX = "fix"

    fun message(): Text {
        val box = BoxBounds.DUNGEON
        val message = Text.empty()
        line(message, Text.literal("Card audit").formatted(Formatting.GOLD, Formatting.BOLD))
        line(message, grey("Checks the cards in the world against the league's catalog, skipping the cubbies"))
        line(message, Text.empty().append(command(HOPPERS)).append(grey(" checks the hopper filters, which must match the catalog exactly")))
        line(message, Text.empty().append(command(ALL)).append(grey(" checks every container: droppers, chests, barrels, shulker boxes and hoppers")))
        line(message, Text.empty().append(command(FIX)).append(grey(" changes the cards in the container you look at to the catalog's tag (builders, sandboxes, dungeons, dev)")))
        line(message, Text.empty().append(command("$FIX $ALL")).append(grey(" does that for every container of the box, except the cubbies")))
        line(message, grey("Options, after hoppers, all or fix all:"))
        line(message, option("box=x1,y1,z1,x2,y2,z2", "the area, default the dungeon from ${box.minX} ${box.minY} ${box.minZ} to ${box.maxX} ${box.maxY} ${box.maxZ}"))
        line(message, option("league=<slug>", "the catalog to compare with, default the run's league or the world's"))
        message.append(Text.literal("Click a command to fill it in, tab completes the options").formatted(Formatting.DARK_GRAY))
        return message
    }

    /** Suggests the options not given yet, and the leagues of the world after `league=` */
    fun suggestOptions(builder: SuggestionsBuilder, leagues: List<String>): CompletableFuture<Suggestions> {
        val typed = builder.remaining
        val current = typed.substringAfterLast(' ')
        val given = typed.split(' ').map { it.substringBefore('=') }.toSet()
        val tokenBuilder = builder.createOffset(builder.start + typed.length - current.length)

        val candidates = if (current.startsWith("${CardAuditOptions.LEAGUE}=")) {
            leagues.map { "${CardAuditOptions.LEAGUE}=$it" }
        } else {
            listOf(CardAuditOptions.BOX, CardAuditOptions.LEAGUE).filter { it !in given || it == current.substringBefore('=') }.map { "$it=" }
        }
        candidates.filter { it.startsWith(current) }.forEach(tokenBuilder::suggest)
        return tokenBuilder.buildFuture()
    }

    private fun command(subcommand: String): MutableText {
        val text = "/$COMMAND $subcommand"
        val style = Style.EMPTY.withFormatting(Formatting.AQUA)
            .withClickEvent(ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "$text "))
            .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, Text.literal("Click to fill in $text")))
        return Text.literal("  $text").setStyle(style)
    }

    private fun option(syntax: String, meaning: String): MutableText =
        Text.empty().append(Text.literal("  $syntax").formatted(Formatting.YELLOW)).append(grey(" $meaning"))

    private fun grey(text: String): MutableText = Text.literal(text).formatted(Formatting.GRAY)

    private fun line(message: MutableText, text: Text) {
        message.append(text).append("\n")
    }
}
