package org.trackedout.scoreblock

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.minecraft.block.Block
import net.minecraft.block.Blocks
import net.minecraft.block.CommandBlock
import net.minecraft.block.entity.CommandBlockBlockEntity
import net.minecraft.registry.RegistryKey
import net.minecraft.registry.RegistryKeys
import net.minecraft.server.MinecraftServer
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.Identifier
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Direction
import org.trackedout.scoreblock.migrate.CommandRuleParser
import org.trackedout.scoreblock.migrate.Conversion
import org.trackedout.scoreblock.rule.ScoreRule
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val REPORT_DIRECTORY = "agronet-reports"

/** What happened to one command block */
@Serializable
data class MigrationEntry(
    val dimension: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val command: String,
    val facing: String,
    val status: String,
    val reason: String? = null,
    /** The rule of the score block, as JSON */
    val rule: String? = null,
    val notes: List<String> = emptyList(),
) {
    fun position() = BlockPos(x, y, z)

    companion object {
        const val WOULD_CONVERT = "would-convert"
        const val CONVERTED = "converted"
        const val UNSUPPORTED = "unsupported"
        const val RESTORED = "restored"
    }
}

@Serializable
data class MigrationReport(val mode: String, val entries: List<MigrationEntry>)

/**
 * Replaces command blocks that only change scores with score blocks, and puts them back. A command block that does
 * anything else, or that is a chain, repeating, conditional or always active, is left as it is and reported. Every
 * run writes a report in `agronet-reports/` of the server, and `undo` reads one.
 */
class ScoreBlockMigration(private val server: MinecraftServer) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /** Looks at the command blocks near [center] and, when [apply] is true, replaces the ones that can be replaced */
    fun migrate(world: ServerWorld, center: BlockPos, radius: Int, apply: Boolean): Pair<MigrationReport, Path> {
        val entries = ScoreBlockScanner.allNear(world, center, radius)
            .filterIsInstance<CommandBlockBlockEntity>()
            .map { inspect(world, it) }
            .map { if (apply && it.status == MigrationEntry.WOULD_CONVERT) replace(world, it) else it }
        val report = MigrationReport(if (apply) "apply" else "dry-run", entries)
        return report to write(report)
    }

    /** Puts back the command blocks of the report that are still score blocks. Returns how many it restored. */
    fun undo(reportName: String): Int {
        val report = json.decodeFromString(MigrationReport.serializer(), Files.readString(reportFile(reportName)))
        return report.entries.count { it.status == MigrationEntry.CONVERTED && restore(it) }
    }

    fun reportNames(): List<String> =
        Files.list(directory()).use { files -> files.map { it.fileName.toString() }.filter { it.endsWith(".json") }.sorted().toList() }

    private fun inspect(world: ServerWorld, entity: CommandBlockBlockEntity): MigrationEntry {
        val state = entity.cachedState
        val command = entity.commandExecutor.command
        val facing = state.get(CommandBlock.FACING).asString()
        fun entry(status: String, reason: String? = null, rule: ScoreRule? = null, notes: List<String> = emptyList()) =
            MigrationEntry(world.registryKey.value.toString(), entity.pos.x, entity.pos.y, entity.pos.z, command, facing, status, reason, rule?.toJson(), notes)

        return when {
            state.block !== Blocks.COMMAND_BLOCK -> entry(MigrationEntry.UNSUPPORTED, "it is a chain or repeating command block")
            state.get(CommandBlock.CONDITIONAL) -> entry(MigrationEntry.UNSUPPORTED, "it is conditional")
            entity.isAuto -> entry(MigrationEntry.UNSUPPORTED, "it is always active")
            else -> convert(command, ::entry)
        }
    }

    private fun convert(command: String, entry: (String, String?, ScoreRule?, List<String>) -> MigrationEntry): MigrationEntry =
        when (val conversion = CommandRuleParser.convert(command)) {
            is Conversion.Unsupported -> entry(MigrationEntry.UNSUPPORTED, conversion.reason, null, emptyList())
            is Conversion.Converted -> {
                val problem = conversion.rule.problem()
                if (problem == null) {
                    entry(MigrationEntry.WOULD_CONVERT, null, conversion.rule, conversion.notes)
                } else {
                    entry(MigrationEntry.UNSUPPORTED, "the rule would not work: $problem", null, emptyList())
                }
            }
        }

    private fun replace(world: ServerWorld, entry: MigrationEntry): MigrationEntry {
        val rule = entry.rule?.let { ScoreRule.fromJson(it) } ?: return entry.copy(status = MigrationEntry.UNSUPPORTED, reason = "its rule could not be read")
        world.setBlockState(entry.position(), ScoreBlocks.block.defaultState, Block.NOTIFY_ALL)
        (world.getBlockEntity(entry.position()) as? ScoreBlockEntity)?.configure(rule)
        return entry.copy(status = MigrationEntry.CONVERTED)
    }

    private fun restore(entry: MigrationEntry): Boolean {
        val world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier.of(entry.dimension))) ?: return false
        val pos = entry.position()
        if (world.getBlockEntity(pos) !is ScoreBlockEntity) {
            return false
        }
        val facing = Direction.byId(entry.facing) ?: Direction.NORTH
        world.setBlockState(pos, Blocks.COMMAND_BLOCK.defaultState.with(CommandBlock.FACING, facing), Block.NOTIFY_ALL)
        (world.getBlockEntity(pos) as? CommandBlockBlockEntity)?.commandExecutor?.command = entry.command
        return true
    }

    private fun write(report: MigrationReport): Path {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val file = directory().resolve("score-migrate-${report.mode}-$time.json")
        Files.writeString(file, json.encodeToString(MigrationReport.serializer(), report))
        return file
    }

    // A report name from a command must stay inside the reports directory
    private fun reportFile(name: String): Path {
        val file = directory().resolve(name).normalize()
        require(file.startsWith(directory().normalize()) && Files.isRegularFile(file)) { "There is no report called $name" }
        return file
    }

    private fun directory(): Path = server.runDirectory.resolve(REPORT_DIRECTORY).also { Files.createDirectories(it) }

    companion object {
        /** Replacing blocks is for the servers where people build, as `rewrite-blocks` is */
        fun mayApplyOn(serverName: String): Boolean = org.trackedout.isSandboxServer(serverName) || serverName.startsWith("builders")
    }
}
