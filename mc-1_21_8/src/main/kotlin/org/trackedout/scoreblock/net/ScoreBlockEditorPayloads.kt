package org.trackedout.scoreblock.net

import net.minecraft.network.RegistryByteBuf
import net.minecraft.network.codec.PacketCodec
import net.minecraft.network.codec.PacketCodecs
import net.minecraft.network.packet.CustomPayload
import net.minecraft.util.Identifier
import net.minecraft.util.math.BlockPos

/*
 * The messages between a score block editor's client and the server. The client mod bundles this package, so it must
 * not use anything that only exists on the server. A rule travels as the JSON of ScoreRule, the same text that is
 * stored in the block.
 */

private const val NAMESPACE = "agronet"

/** Asks the client to open the editor for the score block at [pos]. [ruleJson] is empty when the block has no rule yet. */
data class OpenScoreBlockEditor(val pos: BlockPos, val ruleJson: String) : CustomPayload {
    override fun getId(): CustomPayload.Id<OpenScoreBlockEditor> = ID

    companion object {
        val ID: CustomPayload.Id<OpenScoreBlockEditor> = CustomPayload.Id(Identifier.of(NAMESPACE, "open_score_block_editor"))
        val CODEC: PacketCodec<RegistryByteBuf, OpenScoreBlockEditor> = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, OpenScoreBlockEditor::pos,
            PacketCodecs.STRING, OpenScoreBlockEditor::ruleJson,
            ::OpenScoreBlockEditor,
        )
    }
}

/** The player asks to edit the score block at [pos], for example with the shortcut key */
data class RequestScoreBlockEditor(val pos: BlockPos) : CustomPayload {
    override fun getId(): CustomPayload.Id<RequestScoreBlockEditor> = ID

    companion object {
        val ID: CustomPayload.Id<RequestScoreBlockEditor> = CustomPayload.Id(Identifier.of(NAMESPACE, "request_score_block_editor"))
        val CODEC: PacketCodec<RegistryByteBuf, RequestScoreBlockEditor> = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, RequestScoreBlockEditor::pos,
            ::RequestScoreBlockEditor,
        )
    }
}

/** The editor saved a rule for the score block at [pos] */
data class SaveScoreRule(val pos: BlockPos, val ruleJson: String) : CustomPayload {
    override fun getId(): CustomPayload.Id<SaveScoreRule> = ID

    companion object {
        val ID: CustomPayload.Id<SaveScoreRule> = CustomPayload.Id(Identifier.of(NAMESPACE, "save_score_rule"))
        val CODEC: PacketCodec<RegistryByteBuf, SaveScoreRule> = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, SaveScoreRule::pos,
            PacketCodecs.STRING, SaveScoreRule::ruleJson,
            ::SaveScoreRule,
        )
    }
}

/** The editor asked to fire the score block at [pos], ignoring its cooldown */
data class TestScoreBlock(val pos: BlockPos) : CustomPayload {
    override fun getId(): CustomPayload.Id<TestScoreBlock> = ID

    companion object {
        val ID: CustomPayload.Id<TestScoreBlock> = CustomPayload.Id(Identifier.of(NAMESPACE, "test_score_block"))
        val CODEC: PacketCodec<RegistryByteBuf, TestScoreBlock> = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, TestScoreBlock::pos,
            ::TestScoreBlock,
        )
    }
}
