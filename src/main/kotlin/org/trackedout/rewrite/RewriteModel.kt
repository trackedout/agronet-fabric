package org.trackedout.rewrite

import kotlinx.serialization.Serializable

enum class RewriteMode(val label: String) {
    DRY_RUN("dry-run"),
    APPLY("apply"),
    UNDO("undo"),
}

enum class ChainPosition(val label: String) {
    NONE("none"),
    HEAD("head"),
    MEMBER("member"),
}

/** A command block (or command block minecart) found in the world. */
data class BlockInfo(
    val dimension: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val blockType: String,
    val conditional: Boolean,
    val auto: Boolean,
    val chain: ChainPosition,
    val command: String,
    val entityUuid: String? = null,
) {
    val inChainOrConditional: Boolean
        get() = conditional || chain != ChainPosition.NONE
}

/** Read and write access to the command of one scanned block. */
interface CommandSink {
    fun write(command: String)
}

object ReportStatus {
    const val WOULD_REWRITE = "would-rewrite"
    const val REWRITTEN = "rewritten"
    const val SKIPPED = "skipped"
    const val UNMATCHED_CARD_CALL = "unmatched-card-call"
    const val RESTORED = "restored"
    const val UNDO_SKIPPED = "undo-skipped"
}

@Serializable
data class ReportEntry(
    val dimension: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val blockType: String,
    val conditional: Boolean,
    val auto: Boolean,
    val chain: String,
    val oldCommand: String,
    val newCommand: String? = null,
    val rule: String? = null,
    val status: String,
    val reason: String? = null,
    val flags: List<String> = emptyList(),
    val entityUuid: String? = null,
) {
    fun describe(): String =
        "$dimension $x $y $z $blockType conditional=$conditional auto=$auto chain=$chain" +
            " status=$status flags=${flags.joinToString(",").ifEmpty { "none" }}" +
            " old='$oldCommand' new='${newCommand ?: ""}' reason=${reason ?: "none"} rule=${rule ?: "none"}"
}

@Serializable
data class ReportSummary(
    val scanned: Int,
    val matched: Int,
    val rewritten: Int,
    val wouldRewrite: Int,
    val skipped: Map<String, Int>,
    val unmatchedCardCalls: Int,
    val flaggedChainOrConditional: Int,
)

@Serializable
data class BlockPosition(val x: Int, val y: Int, val z: Int)

@Serializable
data class InventoryMismatch(val x: Int, val y: Int, val z: Int, val inventoryCommand: String, val worldCommand: String)

@Serializable
data class InventoryReport(
    val source: String,
    val inventoryBlocksInScannedBox: Int,
    val inventoryBlocksOutsideBox: Int,
    val inventoryNotFoundInWorld: List<BlockPosition>,
    val foundButNotInInventory: List<BlockPosition>,
    val commandDiffers: List<InventoryMismatch>,
)

@Serializable
data class ReportBox(val from: BlockPosition, val to: BlockPosition)

@Serializable
data class RewriteReport(
    val timestamp: String,
    val mode: String,
    val server: String,
    val dimension: String,
    val box: ReportBox?,
    val includeMinecarts: Boolean,
    val ruleSource: String,
    val ruleCount: Int,
    val summary: ReportSummary,
    val entries: List<ReportEntry>,
    val inventory: InventoryReport? = null,
    val undoOf: String? = null,
)
