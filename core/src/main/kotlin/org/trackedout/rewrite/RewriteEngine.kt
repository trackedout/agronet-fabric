package org.trackedout.rewrite

/** The decision for one scanned block. */
data class BlockDecision(val block: BlockInfo, val outcome: RewriteOutcome)

/** Pure planning of a rewrite pass over scanned blocks. */
class RewriteEngine(private val rewriter: CommandRewriter) {
    fun plan(blocks: List<BlockInfo>): List<BlockDecision> =
        blocks.map { BlockDecision(it, rewriter.rewrite(it.command)) }

    /** Report entries for blocks that matched a rule or called an uncovered card function. */
    fun entries(decisions: List<BlockDecision>, applied: Boolean): List<ReportEntry> =
        decisions.mapNotNull { (block, outcome) ->
            when (outcome) {
                RewriteOutcome.NoMatch -> null
                is RewriteOutcome.Rewrite -> entry(
                    block, if (applied) ReportStatus.REWRITTEN else ReportStatus.WOULD_REWRITE,
                    newCommand = outcome.newCommand, rule = outcome.rule.rule,
                )

                is RewriteOutcome.Skipped -> entry(block, ReportStatus.SKIPPED, rule = outcome.rule.rule, reason = outcome.reason)
                is RewriteOutcome.UnmatchedCardCall -> entry(
                    block, ReportStatus.UNMATCHED_CARD_CALL, reason = "no rule for ${outcome.functionIds.joinToString(", ")}",
                )
            }
        }

    fun summary(scanned: Int, entries: List<ReportEntry>): ReportSummary {
        val skipped = entries.filter { it.status == ReportStatus.SKIPPED }
            .groupingBy { it.reason ?: "unknown" }.eachCount()
        val rewrites = entries.filter { it.status == ReportStatus.REWRITTEN || it.status == ReportStatus.WOULD_REWRITE }
        return ReportSummary(
            scanned = scanned,
            matched = rewrites.size + skipped.values.sum(),
            rewritten = entries.count { it.status == ReportStatus.REWRITTEN },
            wouldRewrite = entries.count { it.status == ReportStatus.WOULD_REWRITE },
            skipped = skipped,
            unmatchedCardCalls = entries.count { it.status == ReportStatus.UNMATCHED_CARD_CALL },
            flaggedChainOrConditional = rewrites.count { it.flags.isNotEmpty() },
        )
    }

    private fun entry(
        block: BlockInfo,
        status: String,
        newCommand: String? = null,
        rule: String? = null,
        reason: String? = null,
    ) = ReportEntry(
        dimension = block.dimension, x = block.x, y = block.y, z = block.z,
        blockType = block.blockType, conditional = block.conditional, auto = block.auto,
        chain = block.chain.label, oldCommand = block.command, newCommand = newCommand,
        rule = rule, status = status, reason = reason, flags = flags(block), entityUuid = block.entityUuid,
    )

    private fun flags(block: BlockInfo): List<String> = buildList {
        if (block.conditional) add("conditional")
        if (block.chain != ChainPosition.NONE) add("chain-${block.chain.label}")
    }
}

/** What undo should do with one entry of an earlier apply report. */
sealed interface UndoDecision {
    data class Restore(val oldCommand: String) : UndoDecision

    data class Skip(val reason: String) : UndoDecision
}

object UndoPlanner {
    /** Summary of an undo pass over the rewritten entries of an earlier report. */
    fun undoSummary(entries: List<ReportEntry>): ReportSummary = ReportSummary(
        scanned = entries.size,
        matched = entries.size,
        rewritten = entries.count { it.status == ReportStatus.RESTORED },
        wouldRewrite = 0,
        skipped = entries.filter { it.status == ReportStatus.UNDO_SKIPPED }.groupingBy { it.reason ?: "unknown" }.eachCount(),
        unmatchedCardCalls = 0,
        flaggedChainOrConditional = 0,
    )

    /** Only rewritten entries are undone, and only if the block still holds the command we wrote. */
    fun decide(entry: ReportEntry, currentCommand: String?): UndoDecision? = when {
        entry.status != ReportStatus.REWRITTEN || entry.newCommand == null -> null
        currentCommand == null -> UndoDecision.Skip("block not found")
        currentCommand != entry.newCommand -> UndoDecision.Skip("command changed since the rewrite")
        else -> UndoDecision.Restore(entry.oldCommand)
    }
}

/** Rewrites are only allowed on the persistent builders and league sandbox servers. */
object RewriteSafety {
    private val ALLOWED_SERVER = Regex("""^(builders\d*|s4\d\d)$""")
    private val DUNGEON_SERVER = Regex("""^d\d{3}$""")

    fun isApplyAllowed(serverName: String) = ALLOWED_SERVER.matches(serverName)

    /** Cards are also fixed on dungeons, which reload their world on every start, so a fix does not outlive the server. */
    fun isCardFixAllowed(serverName: String) = isApplyAllowed(serverName) || DUNGEON_SERVER.matches(serverName)
}
