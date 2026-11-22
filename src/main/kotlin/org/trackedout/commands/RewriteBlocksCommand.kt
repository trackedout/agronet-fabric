package org.trackedout.commands

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.lucko.fabric.api.permissions.v0.Permissions
import net.minecraft.registry.RegistryKey
import net.minecraft.registry.RegistryKeys
import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.CommandManager.argument
import net.minecraft.server.command.CommandManager.literal
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.world.ServerWorld
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.Identifier
import net.minecraft.util.math.BlockPos
import org.slf4j.LoggerFactory
import org.trackedout.Agronet
import org.trackedout.EventsApiWithContext
import org.trackedout.RunContext
import org.trackedout.cards.CardCatalog
import org.trackedout.client.models.Event
import org.trackedout.rewrite.BlockDecision
import org.trackedout.rewrite.CardRuleSource
import org.trackedout.rewrite.CommandRewriter
import org.trackedout.rewrite.CommandSink
import org.trackedout.rewrite.InventoryComparison
import org.trackedout.rewrite.JsonRuleSource
import org.trackedout.rewrite.ReportEntry
import org.trackedout.rewrite.ReportStatus
import org.trackedout.rewrite.RewriteEngine
import org.trackedout.rewrite.RewriteMode
import org.trackedout.rewrite.RewriteOptions
import org.trackedout.rewrite.RewriteOutcome
import org.trackedout.rewrite.RewriteReport
import org.trackedout.rewrite.RewriteRuleSource
import org.trackedout.rewrite.RewriteSafety
import org.trackedout.rewrite.RuleJson
import org.trackedout.rewrite.UndoDecision
import org.trackedout.rewrite.UndoPlanner
import org.trackedout.rewrite.WorldBlocks
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * `rewrite-blocks`: replaces calls to Brilliance functions in command blocks with Agronet commands.
 *
 *  - `dry-run [options]` reports what would change and changes nothing
 *  - `apply [options]` writes the new commands (builders and sandbox servers only)
 *  - `undo <report>` restores the old commands recorded in an apply report
 *  - `dump-rules [file]` writes the current rules as JSON
 *
 * Options are space separated: `box=x1,y1,z1,x2,y2,z2 minecarts inventory=<path> rules=<path> league=<slug>` (the league whose cards to use, default the run's or the world's).
 */
class RewriteBlocksCommand(
    private val serverName: String,
    private val eventsApi: EventsApiWithContext,
) {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val reportJson = Json { prettyPrint = true; prettyPrintIndent = "  "; ignoreUnknownKeys = true; encodeDefaults = true }

    fun node(): LiteralArgumentBuilder<ServerCommandSource> =
        literal("rewrite-blocks")
            .requires(Permissions.require("trackedout.serveradmin.rewrite-blocks", 4))
            .then(rewriteNode("dry-run", RewriteMode.DRY_RUN))
            .then(rewriteNode("apply", RewriteMode.APPLY))
            .then(
                literal("undo").then(
                    argument("report", StringArgumentType.greedyString()).executes { context -> guarded(context) { undo(context) } }
                )
            )
            .then(
                literal("dump-rules")
                    .executes { context -> guarded(context) { dumpRules(context, null) } }
                    .then(
                        argument("file", StringArgumentType.greedyString()).executes { context ->
                            guarded(context) { dumpRules(context, StringArgumentType.getString(context, "file")) }
                        }
                    )
            )

    private fun rewriteNode(name: String, mode: RewriteMode) =
        literal(name)
            .executes { context -> guarded(context) { rewrite(context, mode, null) } }
            .then(
                argument("options", StringArgumentType.greedyString()).executes { context ->
                    guarded(context) { rewrite(context, mode, StringArgumentType.getString(context, "options")) }
                }
            )

    private fun guarded(context: CommandContext<ServerCommandSource>, action: () -> Int): Int =
        try {
            action()
        } catch (e: IllegalArgumentException) {
            fail(context.source, e.message ?: "Invalid arguments")
        } catch (e: Exception) {
            logger.error("rewrite-blocks failed: ${e.message}", e)
            fail(context.source, "rewrite-blocks failed: ${e.message}")
        }

    private fun rewrite(context: CommandContext<ServerCommandSource>, mode: RewriteMode, optionsText: String?): Int {
        val source = context.source
        if (mode == RewriteMode.APPLY && !RewriteSafety.isApplyAllowed(serverName)) {
            return fail(source, "Applying rewrites is only allowed on builders and sandbox servers, this is $serverName")
        }

        val options = RewriteOptions.parse(optionsText)
        val ruleSource = ruleSource(source.server, options)
        val rules = ruleSource.rules()
        val engine = RewriteEngine(CommandRewriter(rules))
        val worldBlocks = WorldBlocks(source.world)

        val scan = worldBlocks.scan(options.box, options.includeMinecarts)
        val decisions = engine.plan(scan.blocks)
        val applied = mode == RewriteMode.APPLY
        if (applied) {
            applyDecisions(decisions, scan.sinks)
        }

        val entries = engine.entries(decisions, applied)
        val report = RewriteReport(
            timestamp = Instant.now().toString(),
            mode = mode.label,
            server = serverName,
            dimension = worldBlocks.dimension,
            box = options.box.report(),
            includeMinecarts = options.includeMinecarts,
            ruleSource = ruleSource.name,
            ruleCount = rules.size,
            summary = engine.summary(scan.blocks.size, entries),
            entries = entries,
            inventory = options.inventoryPath?.let { path ->
                val file = resolve(source.server, path)
                InventoryComparison.compare(file.path, InventoryComparison.load(file), scan.blocks, options.box)
            },
        )
        return finish(source, report, mode)
    }

    private fun applyDecisions(decisions: List<BlockDecision>, sinks: List<CommandSink>) {
        decisions.forEachIndexed { index, decision ->
            val outcome = decision.outcome
            if (outcome is RewriteOutcome.Rewrite) {
                sinks[index].write(outcome.newCommand)
            }
        }
    }

    private fun undo(context: CommandContext<ServerCommandSource>): Int {
        val source = context.source
        if (!RewriteSafety.isApplyAllowed(serverName)) {
            return fail(source, "Undoing rewrites is only allowed on builders and sandbox servers, this is $serverName")
        }

        val reportFile = resolve(source.server, StringArgumentType.getString(context, "report"))
        val earlier = reportJson.decodeFromString<RewriteReport>(reportFile.readText())
        val toUndo = earlier.entries.filter { it.status == ReportStatus.REWRITTEN }

        val entries = toUndo.groupBy { it.dimension }.flatMap { (dimension, dimensionEntries) ->
            val world = findWorld(source.server, dimension)
            if (world == null) {
                dimensionEntries.map { it.copy(status = ReportStatus.UNDO_SKIPPED, reason = "dimension not loaded") }
            } else {
                restore(WorldBlocks(world), dimensionEntries)
            }
        }

        val report = earlier.copy(
            timestamp = Instant.now().toString(),
            mode = RewriteMode.UNDO.label,
            server = serverName,
            summary = UndoPlanner.undoSummary(entries),
            entries = entries,
            inventory = null,
            undoOf = reportFile.path,
        )
        return finish(source, report, RewriteMode.UNDO)
    }

    private fun restore(worldBlocks: WorldBlocks, entries: List<ReportEntry>): List<ReportEntry> {
        val chunks = worldBlocks.chunksOf(entries.map { BlockPos(it.x, it.y, it.z) })
        return worldBlocks.withForcedChunks(chunks) {
            entries.map { entry ->
                val current = worldBlocks.commandSink(entry)
                when (val decision = UndoPlanner.decide(entry, current?.first)) {
                    is UndoDecision.Restore -> {
                        current!!.second.write(decision.oldCommand)
                        entry.copy(status = ReportStatus.RESTORED, reason = null)
                    }

                    is UndoDecision.Skip -> entry.copy(status = ReportStatus.UNDO_SKIPPED, reason = decision.reason)
                    null -> entry.copy(status = ReportStatus.UNDO_SKIPPED, reason = "not a rewritten entry")
                }
            }
        }
    }

    private fun dumpRules(context: CommandContext<ServerCommandSource>, path: String?): Int {
        val source = context.source
        val rules = ruleSource(source.server, RewriteOptions()).rules()
        val file = path?.let { resolve(source.server, it) } ?: reportFile(source.server, "rewrite-rules")
        file.absoluteFile.parentFile?.mkdirs()
        file.writeText(RuleJson.encode(rules) + "\n")
        return say(source, "Wrote ${rules.size} rewrite rules to ${file.absolutePath}")
    }

    private fun finish(source: ServerCommandSource, report: RewriteReport, mode: RewriteMode): Int {
        report.entries.forEach { entry ->
            logger.info("rewrite-blocks ${entry.describe()}")
            if (entry.flags.isNotEmpty() && entry.status != ReportStatus.UNMATCHED_CARD_CALL) {
                logger.warn("rewrite-blocks flagged ${entry.flags.joinToString(",")} block at ${entry.x} ${entry.y} ${entry.z}")
            }
        }

        val file = reportFile(source.server, "rewrite-blocks")
        file.parentFile.mkdirs()
        file.writeText(reportJson.encodeToString(report) + "\n")

        val summary = report.summary
        logger.info("rewrite-blocks ${mode.label} summary $summary report ${file.absolutePath}")
        say(
            source,
            "rewrite-blocks ${mode.label}: scanned ${summary.scanned}, matched ${summary.matched}, " +
                "rewritten ${summary.rewritten}, would rewrite ${summary.wouldRewrite}, " +
                "skipped ${summary.skipped.values.sum()}, unmatched card calls ${summary.unmatchedCardCalls}",
        )
        say(source, "rewrite-blocks report written to ${file.absolutePath}")
        report.inventory?.let {
            say(
                source,
                "Inventory: ${it.inventoryNotFoundInWorld.size} not found in world, " +
                    "${it.foundButNotInInventory.size} found but not in inventory, ${it.commandDiffers.size} with a different command",
            )
        }

        postEvent(report, file)
        return 1
    }

    // Dry runs change nothing, and the API requires a count of at least 1
    private fun postEvent(report: RewriteReport, file: File) {
        val changed = report.summary.rewritten
        if (report.mode == RewriteMode.DRY_RUN.label || changed < 1) {
            return
        }
        val summary = report.summary
        Agronet.runAsyncTask {
            eventsApi.eventsPost(
                Event(
                    name = "blocks-rewritten",
                    player = "server",
                    x = 0.0,
                    y = 0.0,
                    z = 0.0,
                    count = changed,
                    metadata = mapOf(
                        "mode" to report.mode,
                        "scanned" to summary.scanned.toString(),
                        "matched" to summary.matched.toString(),
                        "skipped" to summary.skipped.values.sum().toString(),
                        "unmatched-card-calls" to summary.unmatchedCardCalls.toString(),
                        "dimension" to report.dimension,
                        "report" to file.path,
                    ),
                )
            )
        }
    }

    private fun ruleSource(server: MinecraftServer, options: RewriteOptions): RewriteRuleSource =
        options.rulesPath?.let { JsonRuleSource.fromFile(resolve(server, it)) }
            ?: CardRuleSource(cardCatalog(options))

    private fun cardCatalog(options: RewriteOptions): CardCatalog =
        (options.league?.let { RunContext.catalogStore.get(it) } ?: RunContext.catalog()).cardCatalog

    private fun findWorld(server: MinecraftServer, dimension: String): ServerWorld? =
        server.getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier(dimension)))

    private fun resolve(server: MinecraftServer, path: String): File =
        File(path).let { if (it.isAbsolute) it else File(server.runDirectory, path) }

    private fun reportFile(server: MinecraftServer, prefix: String): File {
        val timestamp = TIMESTAMP_FORMAT.format(Instant.now())
        val directory = File(server.runDirectory, REPORT_DIRECTORY)
        return generateSequence(0) { it + 1 }
            .map { File(directory, "$prefix-$timestamp${if (it == 0) "" else "-$it"}.json") }
            .first { !it.exists() }
            .canonicalFile
    }

    private fun say(source: ServerCommandSource, message: String): Int {
        source.sendFeedback({ Text.literal(message) }, true)
        return 1
    }

    private fun fail(source: ServerCommandSource, message: String): Int {
        source.sendFeedback({ Text.literal(message).formatted(Formatting.RED) }, false)
        return 0
    }

    companion object {
        const val REPORT_DIRECTORY = "agronet-reports"
        private val TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    }
}
