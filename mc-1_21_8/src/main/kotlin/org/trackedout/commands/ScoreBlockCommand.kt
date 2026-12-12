package org.trackedout.commands

import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.minecraft.item.ItemStack
import net.minecraft.server.command.CommandManager.argument
import net.minecraft.server.command.CommandManager.literal
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.hit.BlockHitResult
import org.trackedout.RunContext
import org.trackedout.scoreblock.MigrationEntry
import org.trackedout.scoreblock.ScoreBlockDebug
import org.trackedout.scoreblock.ScoreBlockMigration
import org.trackedout.scoreblock.ScoreBlockEditorServer
import org.trackedout.scoreblock.ScoreBlockEntity
import org.trackedout.scoreblock.ScoreBlockScanner
import org.trackedout.scoreblock.ScoreBlocks
import org.trackedout.scoreblock.ScoreBlockRuntime
import org.trackedout.scoreblock.rule.Once
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.BraceExpansion
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.rule.Trigger
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val REACH_BLOCKS = 6.0

/**
 * `/score-block`: gives score blocks and configures the one the player is looking at. The people who edit a sandbox
 * can use it there, anywhere else it needs a permission level of 2.
 */
class ScoreBlockCommand {
    fun node(): LiteralArgumentBuilder<ServerCommandSource> =
        literal("score-block")
            .requires(ScoreBlockEditorServer::canEdit)
            .then(literal("give").executes(::give))
            .then(literal("show").executes(::show))
            .then(literal("edit").executes(::openEditor))
            .then(literal("test").executes(::test))
            .then(literal("reset-fired").executes(::resetFired))
            .then(literal("copy").executes(::copy))
            .then(literal("paste").executes(::paste))
            .then(literal("tracked").executes(::tracked))
            .then(migrateNode())
            .then(literal("list").executes { list(it, DEFAULT_LIST_RADIUS) }.then(argument("radius", IntegerArgumentType.integer(1, MAX_LIST_RADIUS)).executes { list(it, IntegerArgumentType.getInteger(it, "radius")) }))
            .then(debugNode())
            .then(
                literal("set")
                    .then(setting("objective", StringArgumentType.string()) { rule, context -> withObjectives(rule, StringArgumentType.getString(context, "value")) })
                    .then(setting("name", StringArgumentType.string()) { rule, context -> rule.copy(name = StringArgumentType.getString(context, "value")) })
                    .then(setting("amount", IntegerArgumentType.integer()) { rule, context -> rule.copy(amount = IntegerArgumentType.getInteger(context, "value")) })
                    .then(setting("radius", IntegerArgumentType.integer(1, ScoreRule.MAX_RADIUS)) { rule, context -> rule.copy(radius = IntegerArgumentType.getInteger(context, "value")) })
                    .then(setting("cooldown", IntegerArgumentType.integer(0)) { rule, context -> rule.copy(cooldownTicks = IntegerArgumentType.getInteger(context, "value")) })
                    .then(setting("holder", StringArgumentType.string()) { rule, context -> rule.copy(holder = StringArgumentType.getString(context, "value")) })
                    .then(setting("track", BoolArgumentType.bool()) { rule, context -> rule.copy(track = BoolArgumentType.getBool(context, "value")) })
                    .then(setting("player-cooldown", IntegerArgumentType.integer(0)) { rule, context -> rule.copy(playerCooldownTicks = IntegerArgumentType.getInteger(context, "value")) })
                    .then(choice("operation", ScoreOperation.entries.associateBy { it.jsonName }) { rule, operation -> rule.copy(operation = operation) })
                    .then(setting("min-pulse", IntegerArgumentType.integer(0)) { rule, context -> rule.copy(minPulseTicks = IntegerArgumentType.getInteger(context, "value")) })
                    .then(setting("max-fires", IntegerArgumentType.integer(0)) { rule, context -> rule.copy(maxFires = IntegerArgumentType.getInteger(context, "value")) })
                    .then(setting("max-fires-per-player", IntegerArgumentType.integer(0)) { rule, context -> rule.copy(maxFiresPerPlayer = IntegerArgumentType.getInteger(context, "value")) })
                    .then(choice("trigger", Trigger.entries.associateBy { it.name.lowercase().replace('_', '-') }) { rule, trigger -> rule.copy(trigger = trigger) })
                    .then(choice("once", Once.entries.associateBy { it.name.lowercase().replace('_', '-') }) { rule, once -> rule.copy(once = once) })
                    .then(literal("rule").then(argument("json", StringArgumentType.greedyString()).executes(::setWholeRule)))
                    .then(choice("target", ScoreTarget.entries.associateBy { it.name.lowercase().replace('_', '-') }) { rule, target -> rule.copy(target = target) })
            )

    // A rule with effects and conditions is JSON, which is what a world holds. Whatever is wrong with it is told here
    // and not found when the block fires.
    private fun setWholeRule(context: CommandContext<ServerCommandSource>): Int {
        val entity = lookedAtBlock(context) ?: return fail(context, NOT_LOOKING_AT_ONE)
        val rule = ScoreRule.fromJson(StringArgumentType.getString(context, "json")) ?: return fail(context, "That is not a score block rule")
        val problem = rule.problem()
        if (problem != null) {
            return fail(context, "Not saved: $problem")
        }
        entity.configure(rule)
        describe(context, rule)
        return 1
    }

    private fun migrateNode(): LiteralArgumentBuilder<ServerCommandSource> =
        literal("migrate")
            .then(literal("dry-run").executes { migrate(it, DEFAULT_LIST_RADIUS, apply = false) }.then(radiusArgument { context, radius -> migrate(context, radius, apply = false) }))
            .then(literal("apply").executes { migrate(it, DEFAULT_LIST_RADIUS, apply = true) }.then(radiusArgument { context, radius -> migrate(context, radius, apply = true) }))
            .then(literal("undo").then(argument("report", StringArgumentType.greedyString()).executes(::undoMigration)))

    private fun radiusArgument(run: (CommandContext<ServerCommandSource>, Int) -> Int): ArgumentBuilder<ServerCommandSource, *> =
        argument("radius", IntegerArgumentType.integer(1, MAX_LIST_RADIUS)).executes { run(it, IntegerArgumentType.getInteger(it, "radius")) }

    private fun migrate(context: CommandContext<ServerCommandSource>, radius: Int, apply: Boolean): Int {
        val player = context.source.player ?: return fail(context, "Only a player has a place to look around")
        if (apply && !ScoreBlockMigration.mayApplyOn(RunContext.serverName)) {
            return fail(context, "Command blocks are only replaced on builder and sandbox servers. Use dry-run to see what would change.")
        }
        val (report, file) = ScoreBlockMigration(context.source.server).migrate(context.source.world, player.blockPos, radius, apply)
        val byStatus = report.entries.groupingBy { it.status }.eachCount()
        say(context, "${report.entries.size} command blocks within $radius blocks: $byStatus. Report: ${file.fileName}", Formatting.AQUA)
        report.entries.filter { it.status == MigrationEntry.UNSUPPORTED }.groupingBy { it.reason }.eachCount().entries.take(MAX_REASONS)
            .forEach { (reason, count) -> say(context, "$count left as they are: $reason", Formatting.GRAY) }
        return report.entries.size
    }

    private fun undoMigration(context: CommandContext<ServerCommandSource>): Int {
        if (!ScoreBlockMigration.mayApplyOn(RunContext.serverName)) {
            return fail(context, "Command blocks are only restored on builder and sandbox servers")
        }
        return try {
            val restored = ScoreBlockMigration(context.source.server).undo(StringArgumentType.getString(context, "report"))
            say(context, "Restored $restored command blocks", Formatting.GREEN)
            restored
        } catch (e: IllegalArgumentException) {
            val known = ScoreBlockMigration(context.source.server).reportNames().takeLast(MAX_REASONS).joinToString()
            fail(context, "${e.message}. Reports: $known")
        }
    }

    private fun copy(context: CommandContext<ServerCommandSource>): Int {
        val player = context.source.player ?: return fail(context, "Only a player has something to paste with")
        val rule = lookedAtBlock(context)?.rule ?: return fail(context, "Look at a score block that has a rule, within $REACH_BLOCKS blocks")
        clipboard[player.uuid] = rule
        say(context, "Copied: ${rule.summary()}", Formatting.AQUA)
        return 1
    }

    private fun paste(context: CommandContext<ServerCommandSource>): Int {
        val player = context.source.player ?: return fail(context, "Only a player has something to paste")
        val rule = clipboard[player.uuid] ?: return fail(context, "Copy a rule first, with /score-block copy")
        val entity = lookedAtBlock(context) ?: return fail(context, NOT_LOOKING_AT_ONE)
        entity.configure(rule)
        describe(context, rule)
        return 1
    }

    private fun list(context: CommandContext<ServerCommandSource>, radius: Int): Int {
        val player = context.source.player ?: return fail(context, "Only a player has a place to look around")
        val blocks = ScoreBlockScanner.near(context.source.world, player.blockPos, radius)
        say(context, "${blocks.size} score blocks within $radius blocks, in loaded chunks", Formatting.AQUA)
        blocks.take(MAX_LISTED).forEach { block ->
            val rule = block.rule
            val (text, format) = when {
                rule == null -> "no rule yet" to Formatting.YELLOW
                rule.problem() != null -> "does not work: ${rule.problem()}" to Formatting.RED
                else -> rule.summary() to Formatting.GREEN
            }
            say(context, "${block.pos.x} ${block.pos.y} ${block.pos.z}${if (block.isPowered()) " (powered)" else ""}: $text", format)
        }
        if (blocks.size > MAX_LISTED) {
            say(context, "...and ${blocks.size - MAX_LISTED} more, the nearest are listed", Formatting.GRAY)
        }
        return blocks.size
    }

    private fun tracked(context: CommandContext<ServerCommandSource>): Int {
        val tracked = ScoreBlockRuntime.tracked ?: return fail(context, "The server has not finished starting")
        val objectives = tracked.all()
        say(context, "${objectives.size} tracked objectives (what asked for each is only known since the server started)", Formatting.AQUA)
        objectives.forEach { objective ->
            val origins = tracked.originsOf(objective)
            say(context, "$objective: ${if (origins.isEmpty()) "from the world's file" else origins.take(MAX_ORIGINS).joinToString()}", Formatting.GRAY)
        }
        return objectives.size
    }

    private fun resetFired(context: CommandContext<ServerCommandSource>): Int {
        ScoreBlockRuntime.engine?.ledger?.clear() ?: return fail(context, "The server has not finished starting")
        say(context, "Score blocks no longer remember what they fired in this run", Formatting.AQUA)
        return 1
    }

    private fun debugNode(): LiteralArgumentBuilder<ServerCommandSource> =
        literal("debug")
            .executes(::debugStatus)
            .then(literal("on").executes { debugWatch(it, true) })
            .then(literal("off").executes { debugWatch(it, false) })
            .then(literal("log").then(argument("enabled", BoolArgumentType.bool()).executes(::debugLog)))

    private fun debugStatus(context: CommandContext<ServerCommandSource>): Int {
        val watching = context.source.player?.let(ScoreBlockDebug::isWatching) ?: false
        say(context, "Debug messages for you: ${onOff(watching)}. Server log: ${onOff(ScoreBlockDebug.logging)}", Formatting.AQUA)
        return 1
    }

    private fun debugWatch(context: CommandContext<ServerCommandSource>, enabled: Boolean): Int {
        val player = context.source.player ?: return fail(context, "Only a player can watch score blocks")
        ScoreBlockDebug.watch(player, enabled)
        say(context, "Debug messages for score blocks: ${onOff(enabled)}", Formatting.AQUA)
        return 1
    }

    private fun debugLog(context: CommandContext<ServerCommandSource>): Int {
        ScoreBlockDebug.logging = BoolArgumentType.getBool(context, "enabled")
        say(context, "Score block lines in the server log: ${onOff(ScoreBlockDebug.logging)}", Formatting.AQUA)
        return 1
    }

    private fun onOff(enabled: Boolean) = if (enabled) "on" else "off"

    private fun <T> setting(
        name: String,
        type: com.mojang.brigadier.arguments.ArgumentType<T>,
        change: (ScoreRule, CommandContext<ServerCommandSource>) -> ScoreRule,
    ): ArgumentBuilder<ServerCommandSource, *> =
        literal(name).then(argument("value", type).executes { context -> edit(context) { change(it, context) } })

    private fun <T> choice(name: String, options: Map<String, T>, change: (ScoreRule, T) -> ScoreRule): ArgumentBuilder<ServerCommandSource, *> {
        val node = literal(name)
        options.forEach { (optionName, option) ->
            node.then(literal(optionName).executes { context -> edit(context) { change(it, option) } })
        }
        return node
    }

    private fun give(context: CommandContext<ServerCommandSource>): Int {
        val player = context.source.player ?: return fail(context, "Only a player can be given a score block")
        player.giveItemStack(ItemStack(ScoreBlocks.item))
        say(context, "Place it, look at it and use /score-block set objective <name> to configure it", Formatting.GREEN)
        return 1
    }

    private fun show(context: CommandContext<ServerCommandSource>): Int {
        val entity = lookedAtBlock(context) ?: return fail(context, NOT_LOOKING_AT_ONE)
        describe(context, entity.rule)
        return 1
    }

    private fun openEditor(context: CommandContext<ServerCommandSource>): Int {
        val player = context.source.player ?: return fail(context, "Only a player can open the editor")
        val hit = player.raycast(REACH_BLOCKS, 1.0f, false) as? BlockHitResult
        val entity = hit?.let { context.source.world.getBlockEntity(it.blockPos) } as? ScoreBlockEntity
            ?: return fail(context, NOT_LOOKING_AT_ONE)
        if (!ScoreBlockEditorServer.openEditorFor(player, entity.pos)) {
            return fail(context, "The editor needs the Agronet client mod. Use /score-block set instead")
        }
        return 1
    }

    private fun test(context: CommandContext<ServerCommandSource>): Int {
        val entity = lookedAtBlock(context) ?: return fail(context, NOT_LOOKING_AT_ONE)
        val report = entity.fire(context.source.world, asTest = true)
        if (!report.fired) {
            return fail(context, "Did not fire: ${report.message}")
        }
        say(context, "Fired the block", Formatting.GREEN)
        return 1
    }

    /** [text] can be a brace pattern such as `hh.{total,run}.points`, which a rule with effects that differ keeps as it is */
    private fun withObjectives(rule: ScoreRule, text: String): ScoreRule {
        val shared = rule.sharedObjectives() ?: return rule.copy(objective = text)
        val expansion = BraceExpansion.expand(text)
        return shared.rule.withObjectives(if (expansion.problem == null) expansion.names else listOf(text))
    }

    private fun edit(context: CommandContext<ServerCommandSource>, change: (ScoreRule) -> ScoreRule): Int {
        val entity = lookedAtBlock(context) ?: return fail(context, NOT_LOOKING_AT_ONE)
        val updated = change(entity.rule ?: ScoreRule(objective = ""))
        entity.configure(updated)
        describe(context, updated)
        return 1
    }

    private fun describe(context: CommandContext<ServerCommandSource>, rule: ScoreRule?) {
        if (rule == null) {
            say(context, "This score block has no rule yet", Formatting.YELLOW)
            return
        }
        say(context, rule.summary(), Formatting.AQUA)
        rule.problem()?.let { say(context, "It does not work yet: $it", Formatting.YELLOW) }
    }

    private fun lookedAtBlock(context: CommandContext<ServerCommandSource>): ScoreBlockEntity? {
        val player = context.source.player ?: return null
        val hit = player.raycast(REACH_BLOCKS, 1.0f, false) as? BlockHitResult ?: return null
        return context.source.world.getBlockEntity(hit.blockPos) as? ScoreBlockEntity
    }

    private fun say(context: CommandContext<ServerCommandSource>, message: String, format: Formatting) {
        context.source.sendFeedback({ Text.literal(message).formatted(format) }, false)
    }

    private fun fail(context: CommandContext<ServerCommandSource>, message: String): Int {
        context.source.sendError(Text.literal(message))
        return 0
    }

    private val clipboard = ConcurrentHashMap<UUID, ScoreRule>()

    private companion object {
        const val DEFAULT_LIST_RADIUS = 32
        const val MAX_LIST_RADIUS = 128
        const val MAX_LISTED = 20
        const val MAX_ORIGINS = 5
        const val MAX_REASONS = 8
        const val NOT_LOOKING_AT_ONE = "Look at a score block, within $REACH_BLOCKS blocks"
    }
}
