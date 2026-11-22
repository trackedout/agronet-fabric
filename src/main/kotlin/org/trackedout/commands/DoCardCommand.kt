package org.trackedout.commands

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.minecraft.command.CommandSource
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.slf4j.LoggerFactory
import org.trackedout.cards.AgronetAction
import org.trackedout.cards.CardFamily
import org.trackedout.cards.CardOpExecutor
import org.trackedout.cards.CardPlans
import org.trackedout.RunContext
import org.trackedout.data.CatalogUnavailableException

/**
 * `do2-card play|buy|available <slug>`: does everything the Brilliance function
 * `do2:cards/<family>/<slug>` does (log, scores, advancement counting) plus the
 * Agronet card event, without going through the numeric dispatch tables.
 */
class DoCardCommand(private val cardInteractions: CardInteractionCommand) {
    private val logger = LoggerFactory.getLogger("Agronet")

    private val executor = CardOpExecutor { source, holder, action -> handle(source, holder, action) }

    fun slugSuggestions(family: CardFamily, builder: SuggestionsBuilder) =
        CommandSource.suggestMatching(CardPlans.slugs(family), builder)

    fun run(context: CommandContext<ServerCommandSource>, family: CardFamily): Int {
        val slug = StringArgumentType.getString(context, "card")
        val catalog = try {
            RunContext.catalog().cardCatalog
        } catch (e: CatalogUnavailableException) {
            logger.error("do2-card ${family.dir} $slug refused: ${e.message}")
            context.source.sendFeedback({ Text.literal(e.message!!).formatted(Formatting.RED) }, false)
            return 0
        }
        val plan = CardPlans.plan(family, slug, catalog)
        if (plan == null) {
            context.source.sendFeedback(
                { Text.literal("Unknown ${family.dir} card: $slug").formatted(Formatting.RED) },
                false,
            )
            return 0
        }

        executor.execute(context.source, plan)
        return 1
    }

    private fun handle(
        source: ServerCommandSource,
        holder: ServerPlayerEntity,
        action: AgronetAction,
    ) {
        cardInteractions.process(source, holder, action.handler, action.argument, action.count)
    }
}
