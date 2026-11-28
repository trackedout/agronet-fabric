package org.trackedout.commands

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.lucko.fabric.api.permissions.v0.Permissions
import net.minecraft.server.command.CommandManager.argument
import net.minecraft.server.command.CommandManager.literal
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.slf4j.LoggerFactory
import org.trackedout.RunContext
import org.trackedout.audit.CardAuditChat
import org.trackedout.audit.CardAuditOptions
import org.trackedout.audit.CardAuditReport
import org.trackedout.audit.CardAuditResult
import org.trackedout.audit.CardItemAudit
import org.trackedout.audit.WorldCardStacks
import org.trackedout.data.LeagueCatalog
import java.time.Instant

/**
 * `card-audit [options]`: checks that every card of the league's catalog is in a hopper of the world exactly as
 * the catalog has it, because the hoppers filter the cards in the game. It changes nothing.
 *
 * Options are space separated: `box=x1,y1,z1,x2,y2,z2 league=<slug> all` (`all` checks every container, not only hoppers).
 */
class CardAuditCommand(private val serverName: String) {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val reportJson = Json { prettyPrint = true; prettyPrintIndent = "  "; encodeDefaults = true }

    fun node(): LiteralArgumentBuilder<ServerCommandSource> =
        literal("card-audit")
            .requires(Permissions.require("trackedout.serveradmin.card-audit", 4))
            .executes { context -> guarded(context, null) }
            .then(
                argument("options", StringArgumentType.greedyString()).executes { context ->
                    guarded(context, StringArgumentType.getString(context, "options"))
                }
            )

    private fun guarded(context: CommandContext<ServerCommandSource>, optionsText: String?): Int =
        try {
            audit(context.source, CardAuditOptions.parse(optionsText))
        } catch (e: IllegalArgumentException) {
            fail(context.source, e.message ?: "Invalid arguments")
        } catch (e: Exception) {
            logger.error("card-audit failed: ${e.message}", e)
            fail(context.source, "card-audit failed: ${e.message}")
        }

    private fun audit(source: ServerCommandSource, options: CardAuditOptions): Int {
        val catalog = catalogOf(options)
        val worldStacks = WorldCardStacks(source.world)
        val stacks = worldStacks.scan(options.box, options.allContainers)
        val result = CardItemAudit(catalog.cardCatalog).audit(stacks)

        val report = CardAuditReport(
            timestamp = Instant.now().toString(),
            server = serverName,
            dimension = worldStacks.dimension,
            league = catalog.slug,
            box = options.box.report(),
            allContainers = options.allContainers,
            result = result,
        )
        val file = ReportFiles.next(source.server, "card-audit")
        file.parentFile.mkdirs()
        file.writeText(reportJson.encodeToString(report) + "\n")

        logFindings(result)
        val chat = CardAuditChat(catalog.slug, scopeOf(options), result, { catalog.cardCatalog.require(it).name }, file.absolutePath)
        reply(source, chat.message())
        return 1
    }

    private fun catalogOf(options: CardAuditOptions): LeagueCatalog =
        options.league?.let { RunContext.catalogStore.get(it) } ?: RunContext.catalog()

    private fun logFindings(result: CardAuditResult) {
        result.mismatches.forEach { mismatch ->
            val where = mismatch.location
            val fields = mismatch.differences.joinToString("; ") { "${it.path} expected ${it.expected} but was ${it.actual}" }
            logger.warn("card-audit ${mismatch.card} in ${where.container} at ${where.x} ${where.y} ${where.z} slot ${where.slot} differs: $fields")
        }
        result.namedLikeCardWithWrongModelData.forEach {
            logger.warn("card-audit ${it.card} named stack at ${it.location.x} ${it.location.y} ${it.location.z} has model data ${it.modelData}")
        }
    }

    private fun scopeOf(options: CardAuditOptions) = if (options.allContainers) "all containers" else "hoppers"

    // A player gets the message even when the sendCommandFeedback game rule is off, the console and rcon get it as feedback
    private fun reply(source: ServerCommandSource, message: Text) {
        source.player?.sendMessage(message) ?: source.sendFeedback({ message }, false)
    }

    private fun fail(source: ServerCommandSource, message: String): Int {
        source.sendFeedback({ Text.literal(message).formatted(Formatting.RED) }, false)
        return 0
    }

}
