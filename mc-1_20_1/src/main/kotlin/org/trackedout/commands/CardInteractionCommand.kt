package org.trackedout.commands

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.trackedout.EventsApiWithContext
import org.trackedout.RunContext
import org.trackedout.client.apis.InventoryApi
import org.trackedout.client.models.Card
import org.trackedout.client.models.Event
import org.trackedout.data.CatalogUnavailableException
import org.trackedout.runType
import org.trackedout.sendMessage

class CardInteractionCommand(
    private val inventoryApi: InventoryApi,
    private val eventsApi: EventsApiWithContext,
    private val serverName: String,
) {
    private val logger: Logger
        get() = LoggerFactory.getLogger("Agronet")

    fun run(context: CommandContext<ServerCommandSource>, operation: String): Int =
        try {
            runOperation(context, operation)
        } catch (e: CatalogUnavailableException) {
            logger.error("/$operation refused: ${e.message}")
            context.source.sendMessage(e.message!!, Formatting.RED)
            0
        }

    private fun runOperation(context: CommandContext<ServerCommandSource>, operation: String): Int {
        val rawCard = StringArgumentType.getString(context, "card")

        val count = try {
            IntegerArgumentType.getInteger(context, "count")
        } catch (e: Exception) {
            1
        }

        val player = context.source.player
        if (player == null) {
            val cardName = resolveCardName(context.source, rawCard)
            logger.warn("Attempting to run /$operation { cardName=${cardName} }, but command is not run as a player, ignoring...")
            context.source.sendFeedback(
                { Text.literal("Attempting to run $operation command, but command is not run as a player, ignoring...") },
                true
            )

            return -1
        }

        return process(context.source, player, operation, rawCard, count)
    }

    // Brilliance sends kebab-case names; Agronet uses the card's shorthand
    private fun resolveCardName(source: ServerCommandSource, rawCard: String): String {
        val cardName = rawCard.replace("-", "_")
        RunContext.findCard(cardName)?.let { card ->
            return card.shorthand
        }

        source.sendMessage("Card $cardName not found in Brilliance data", Formatting.RED)
        logger.warn("Card $cardName not found in Brilliance data")
        return cardName
    }

    /** Handles a card event for [player], as `execute as <player> run <operation> <rawCard>` would. */
    fun process(
        source: ServerCommandSource,
        player: ServerPlayerEntity,
        operation: String,
        rawCard: String,
        count: Int = 1,
    ): Int {
        var cardName = resolveCardName(source, rawCard)
        val playerName = player.name.string
        val x = player.x
        val y = player.y
        val z = player.z

        source.sendFeedback(
            {
                Text.literal(
                    "Processing /$operation { cardName=${cardName} } for player $playerName " +
                        "at location [$x, $y, $z]"
                )
            },
            true
        )

        try {
            eventsApi.eventsPost(
                Event(
                    name = "$operation-${cardName}",
                    player = playerName,
                    x = x,
                    y = y,
                    z = z,
                    count = count,
                )
            )

            when (operation) {
                "card-bought" -> {
                    source.sendMessage(
                        "Adding $cardName to $playerName's deck as a result of a purchasing event",
                        Formatting.GRAY
                    )
                    inventoryApi.inventoryAddCardPost(
                        card = Card(
                            name = cardName,
                            player = playerName,
                            server = serverName,
                            deckType = RunContext.playerContext(playerName).runType(),
                        )
                    )
                }

                "card-played" -> {
                    if (RunContext.findCard(cardName)?.isEthereal == true) {

                        if (RunContext.suppressCardDeletion) {
                            source.sendMessage(
                                "Suppression of card deletion is enabled, not deleting $cardName from $playerName's deck",
                                Formatting.GRAY
                            )

                        } else {
                            source.sendMessage(
                                "Deleting $cardName from $playerName's deck as it is an ethereal card",
                                Formatting.GRAY
                            )
                            inventoryApi.inventoryDeleteCardPost(
                                card = Card(
                                    name = cardName,
                                    player = playerName,
                                    server = serverName,
                                    deckType = RunContext.playerContext(playerName).runType(),
                                )
                            )

                            eventsApi.eventsPost(
                                Event(
                                    name = "card-deleted-${cardName}",
                                    player = playerName,
                                    x = x,
                                    y = y,
                                    z = z,
                                    count = 1,
                                )
                            )
                        }

                    } else {
                        source.sendMessage(
                            "$cardName is NOT an ethereal card, keeping it in $playerName's deck",
                            Formatting.GRAY
                        )
                    }
                }

                "add-item" -> {
                    cardName = cardName.uppercase() // Brilliance sends 'shard-fragment' but we want 'SHARD_FRAGMENT'
                    source.sendMessage(
                        "Adding $count copies of $cardName to $playerName's deck",
                        Formatting.GRAY
                    )
                    for (i in 1 until count + 1) {
                        inventoryApi.inventoryAddCardPost(
                            Card(
                                name = cardName,
                                player = playerName,
                                server = serverName,
                                deckType = RunContext.playerContext(playerName).runType(),
                            )
                        )
                    }
                }

                else -> {
                    logger.info("Not performing any additional action for card event type: $operation")
                }
            }

            source.sendFeedback(
                {
                    Text.literal(
                        "Successfully sent $cardName $operation event for player $playerName to Dunga Dunga"
                    )
                },
                true
            )

        } catch (e: Exception) {
            logger.error("Failed to call Inventory API: ${e.message}")
            e.printStackTrace()
            source.sendFeedback(
                { Text.literal("Failed to call Inventory API: ${e.message}") },
                true
            )
        }

        return 1
    }
}
