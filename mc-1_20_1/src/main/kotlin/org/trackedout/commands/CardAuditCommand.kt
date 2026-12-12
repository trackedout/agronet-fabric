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
import net.minecraft.util.hit.BlockHitResult
import net.minecraft.util.hit.HitResult
import org.slf4j.LoggerFactory
import org.trackedout.RunContext
import org.trackedout.audit.CardAuditChat
import org.trackedout.audit.CardFixAllChat
import org.trackedout.audit.CardFixChat
import org.trackedout.audit.CardFixReport
import org.trackedout.audit.CardStackFixer
import org.trackedout.audit.FixedContainer
import org.trackedout.audit.CardAuditHelp
import org.trackedout.audit.CardAuditOptions
import org.trackedout.audit.CardAuditReport
import org.trackedout.audit.CardAuditResult
import org.trackedout.audit.CardItemAudit
import org.trackedout.audit.Cubbies
import org.trackedout.audit.WorldCardStacks
import org.trackedout.data.LeagueCatalog
import org.trackedout.data.LeagueRegistry
import java.time.Instant

/**
 * `card-audit`: checks the cards in the world against the league's catalog, because the hoppers filter the cards
 * in the game and only let through a card with exactly the catalog's tag. It changes nothing.
 *
 *  - `card-audit` shows the help
 *  - `card-audit hoppers [options]` checks the hoppers and hopper minecarts
 *  - `card-audit all [options]` checks every container
 *  - `card-audit fix` gives the cards in the container the player looks at the catalog's tag. It only runs where [fixAllowed]:
 *    builders, sandboxes, dungeons and the dev cluster, whose dungeons reload their world on every start
 *  - `card-audit fix all [options]` does that for every container and hopper minecart of the box, except the cubbies
 *
 * Options are space separated: `box=x1,y1,z1,x2,y2,z2 league=<slug>`.
 */
class CardAuditCommand(private val serverName: String, private val fixAllowed: Boolean) {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val reportJson = Json { prettyPrint = true; prettyPrintIndent = "  "; encodeDefaults = true }

    fun node(): LiteralArgumentBuilder<ServerCommandSource> =
        literal(CardAuditHelp.COMMAND)
            .requires(Permissions.require("trackedout.serveradmin.card-audit", 4))
            .executes { context -> help(context.source) }
            .then(auditNode(CardAuditHelp.HOPPERS, allContainers = false))
            .then(auditNode(CardAuditHelp.ALL, allContainers = true))
            .then(
                literal(CardAuditHelp.FIX)
                    .executes { context -> guardedFix(context.source) }
                    .then(optionsNode(CardAuditHelp.ALL) { context, options -> guardedFixAll(context.source, options) })
            )

    private fun auditNode(name: String, allContainers: Boolean) =
        optionsNode(name) { context, options -> guarded(context, options, allContainers) }

    private fun optionsNode(name: String, run: (CommandContext<ServerCommandSource>, String?) -> Int) =
        literal(name)
            .executes { context -> run(context, null) }
            .then(
                argument("options", StringArgumentType.greedyString())
                    .suggests { _, builder -> CardAuditHelp.suggestOptions(builder, worldLeagues()) }
                    .executes { context -> run(context, StringArgumentType.getString(context, "options")) }
            )

    private fun help(source: ServerCommandSource): Int {
        reply(source, CardAuditHelp.message())
        return 1
    }

    private fun worldLeagues(): List<String> = RunContext.worldSlug?.let(LeagueRegistry::slugsInWorld).orEmpty()

    private fun guarded(context: CommandContext<ServerCommandSource>, optionsText: String?, allContainers: Boolean): Int =
        try {
            audit(context.source, CardAuditOptions.parse(optionsText).copy(allContainers = allContainers))
        } catch (e: IllegalArgumentException) {
            fail(context.source, e.message ?: "Invalid arguments")
        } catch (e: Exception) {
            logger.error("card-audit failed: ${e.message}", e)
            fail(context.source, "card-audit failed: ${e.message}")
        }

    private fun guardedFix(source: ServerCommandSource): Int =
        try {
            fix(source)
        } catch (e: Exception) {
            logger.error("card-audit fix failed: ${e.message}", e)
            fail(source, "card-audit fix failed: ${e.message}")
        }

    private fun guardedFixAll(source: ServerCommandSource, optionsText: String?): Int =
        try {
            fixAll(source, CardAuditOptions.parse(optionsText))
        } catch (e: IllegalArgumentException) {
            fail(source, e.message ?: "Invalid arguments")
        } catch (e: Exception) {
            logger.error("card-audit fix all failed: ${e.message}", e)
            fail(source, "card-audit fix all failed: ${e.message}")
        }

    private fun fixAll(source: ServerCommandSource, options: CardAuditOptions): Int {
        if (!fixAllowed) {
            return fail(source, fixNotAllowedMessage("fix all"))
        }
        val catalog = catalogOf(options)
        val fixer = CardStackFixer(catalog.cardCatalog, Cubbies.AREAS)
        val containers = WorldCardStacks(source.world).withAllContainers(options.box) { found -> found.map(fixer::fix) }
        val fixed = containers.filter { it.fixed.isNotEmpty() }
        val reportPath = fixed.takeIf { it.isNotEmpty() }?.let { writeFixReport(source, catalog.slug, it) }

        logFixes(fixed, source.player?.name?.string)
        reply(source, CardFixAllChat(catalog.slug, containers.size, fixed, { catalog.cardCatalog.require(it).name }, reportPath).message())
        return 1
    }

    private fun fixNotAllowedMessage(command: String) =
        "card-audit $command only changes builders, sandboxes, dungeons and dev servers, this is $serverName"

    private fun logFixes(containers: List<FixedContainer>, playerName: String?) {
        containers.forEach { container ->
            val where = container.container
            container.fixed.forEach { logger.info("card-audit fix ${it.card} in slot ${it.slot} at ${where.x} ${where.y} ${where.z} by ${playerName ?: "the console"}") }
        }
    }

    private fun fix(source: ServerCommandSource): Int {
        if (!fixAllowed) {
            return fail(source, fixNotAllowedMessage("fix"))
        }
        val player = source.player ?: return fail(source, "card-audit fix needs a player, it fixes the container they look at")
        val hit = player.raycast(REACH_BLOCKS, 1.0f, false) as? BlockHitResult
        val pos = hit?.takeIf { it.type == HitResult.Type.BLOCK }?.blockPos
            ?: return fail(source, "Look at a container within $REACH_BLOCKS blocks")
        val containers = WorldCardStacks(source.world).containersAt(pos)
        if (containers.isEmpty()) {
            return fail(source, "The block at ${pos.x} ${pos.y} ${pos.z} is not a container")
        }

        val catalog = catalogOf(CardAuditOptions())
        val fixer = CardStackFixer(catalog.cardCatalog)
        val fixed = containers.map(fixer::fix)
        val reportPath = fixed.takeIf { result -> result.any { it.fixed.isNotEmpty() } }?.let { writeFixReport(source, catalog.slug, it) }

        logFixes(fixed, player.name.string)
        reply(source, CardFixChat(catalog.slug, fixed, { catalog.cardCatalog.require(it).name }, reportPath).message())
        return 1
    }

    private fun writeFixReport(source: ServerCommandSource, league: String, containers: List<FixedContainer>): String {
        val report = CardFixReport(Instant.now().toString(), serverName, source.player?.name?.string, league, containers)
        val file = ReportFiles.next(source.server, "card-audit-fix")
        file.parentFile.mkdirs()
        file.writeText(reportJson.encodeToString(report) + "\n")
        return file.absolutePath
    }

    private fun audit(source: ServerCommandSource, options: CardAuditOptions): Int {
        val catalog = catalogOf(options)
        val worldStacks = WorldCardStacks(source.world)
        val stacks = worldStacks.scan(options.box, options.allContainers)
        val result = CardItemAudit(catalog.cardCatalog, Cubbies.AREAS).audit(stacks)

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
        val player = source.player
        if (player != null) {
            player.sendMessage(message)
            return
        }
        logger.info("card-audit result:\n${message.string}")
        source.sendFeedback({ consoleMessage(message) }, false)
    }

    // An rcon response is limited to about 4 KB, a longer one fails in rcon-cli
    private fun consoleMessage(message: Text): Text {
        val text = message.string
        if (text.toByteArray().size <= RCON_RESPONSE_LIMIT) {
            return message
        }
        val header = text.lines().take(HEADER_LINES).joinToString("\n")
        return Text.literal("$header\nThe full result is too long for the console, it is in the server log and the report")
    }

    private fun fail(source: ServerCommandSource, message: String): Int {
        source.sendFeedback({ Text.literal(message).formatted(Formatting.RED) }, false)
        return 0
    }


    private companion object {
        const val REACH_BLOCKS = 8.0
        const val RCON_RESPONSE_LIMIT = 4000
        const val HEADER_LINES = 3
    }
}
