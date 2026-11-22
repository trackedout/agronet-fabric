package org.trackedout.cards

import java.io.File

/** The datapack under test, located via the `brilliance.functions` system property (see build.gradle). */
object BrillianceFunctions {
    private val root = File(System.getProperty("brilliance.functions") ?: error("brilliance.functions is not set"))

    fun file(functionPath: String) = File(root, "$functionPath.mcfunction")

    fun listSlugs(directory: String): Set<String> =
        File(root, directory).listFiles { f -> f.extension == "mcfunction" }
            .orEmpty()
            .map { it.nameWithoutExtension }
            .toSet()

    fun parse(functionPath: String): ParsedFunction = McFunctionParser.parse(file(functionPath).readLines())
}

data class ParsedFunction(val ops: List<CardOp>, val unsupportedLines: List<String>)

/**
 * Reads the subset of mcfunction syntax the generated card functions use and maps it
 * to [CardOp]s. Comments and blank lines are ignored; anything else is reported as unsupported.
 */
object McFunctionParser {
    private const val HOLDER_SELECTOR = "@p[tag=do2.received_shulker]"
    private const val DUNGEON = "\$dungeon"
    private const val AS_HOLDER_PREFIX = "execute as $HOLDER_SELECTOR run "

    private val LOG = Regex("""^execute as @a\[scores=\{do2\.logs\.cards=(\d+)\.\.}] run tellraw @s (.+)$""")
    private val SCORE_CHANGE = Regex("""^scoreboard players (add|set) (\S+) (\S+) (-?\d+)$""")
    private val SCORE_ADD_FROM = Regex("""^scoreboard players operation (\S+) (\S+) \+= (\S+) (\S+)$""")
    private val FUNCTION = Regex("""^function (\S+)$""")

    fun parse(lines: List<String>): ParsedFunction {
        val ops = mutableListOf<CardOp>()
        val unsupported = mutableListOf<String>()
        lines.map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line -> parseLine(line)?.let(ops::add) ?: unsupported.add(line) }
        return ParsedFunction(ops, unsupported)
    }

    private fun parseLine(line: String): CardOp? {
        LOG.matchEntire(line)?.let { return CardOp.Log(it.groupValues[1].toInt(), it.groupValues[2]) }

        val asHolder = line.startsWith(AS_HOLDER_PREFIX)
        val command = line.removePrefix(AS_HOLDER_PREFIX)

        SCORE_CHANGE.matchEntire(command)?.let { match ->
            val (mode, target, objective, value) = match.destructured
            return CardOp.ScoreChange.of(
                if (mode == "add") ScoreMode.ADD else ScoreMode.SET,
                target(target, asHolder) ?: return null,
                objective,
                value.toInt(),
                asHolder,
            )
        }
        SCORE_ADD_FROM.matchEntire(command)?.let { match ->
            val (target, objective, source, sourceObjective) = match.destructured
            return CardOp.ScoreAddFrom.of(
                target(target, asHolder) ?: return null,
                objective,
                target(source, asHolder) ?: return null,
                sourceObjective,
                asHolder,
            )
        }
        FUNCTION.matchEntire(command)?.let { match ->
            return if (asHolder) CardOp.RunFunctionAsHolder(match.groupValues[1]) else null
        }
        return null
    }

    // `@s` only means the holder when the line runs `as` the holder
    private fun target(token: String, asHolder: Boolean): ScoreTarget? = when {
        token == DUNGEON -> ScoreTarget.DUNGEON
        token == HOLDER_SELECTOR -> ScoreTarget.HOLDER
        token == "@s" && asHolder -> ScoreTarget.HOLDER
        else -> null
    }
}
