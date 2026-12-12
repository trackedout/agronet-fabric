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

/** What a score block just did, shown to the players who watch score blocks */
enum class ActivityKind { SIGNAL_ON, SIGNAL_OFF, FIRED, NOT_FIRED }

/** A score block at [pos] had a signal change or was asked to fire. [message] says why or what changed. */
data class ScoreBlockActivity(val pos: BlockPos, val kind: ActivityKind, val message: String) : CustomPayload {
    override fun getId(): CustomPayload.Id<ScoreBlockActivity> = ID

    /** One line for chat */
    fun line(): String {
        val what = when (kind) {
            ActivityKind.SIGNAL_ON -> "signal on"
            ActivityKind.SIGNAL_OFF -> "signal off"
            ActivityKind.FIRED -> "fired: $message"
            ActivityKind.NOT_FIRED -> "did not fire: $message"
        }
        return "Score block ${pos.x} ${pos.y} ${pos.z} $what"
    }

    companion object {
        val ID: CustomPayload.Id<ScoreBlockActivity> = CustomPayload.Id(Identifier.of(NAMESPACE, "score_block_activity"))
        val CODEC: PacketCodec<RegistryByteBuf, ScoreBlockActivity> = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, ScoreBlockActivity::pos,
            PacketCodecs.STRING.xmap({ ActivityKind.valueOf(it) }, { it.name }), ScoreBlockActivity::kind,
            PacketCodecs.STRING, ScoreBlockActivity::message,
            ::ScoreBlockActivity,
        )
    }
}

/** The player wants to be sent the [ScoreBlockActivity] of every score block, or no longer wants it */
data class SetScoreBlockDebug(val enabled: Boolean) : CustomPayload {
    override fun getId(): CustomPayload.Id<SetScoreBlockDebug> = ID

    companion object {
        val ID: CustomPayload.Id<SetScoreBlockDebug> = CustomPayload.Id(Identifier.of(NAMESPACE, "set_score_block_debug"))
        val CODEC: PacketCodec<RegistryByteBuf, SetScoreBlockDebug> = PacketCodec.tuple(
            PacketCodecs.BOOLEAN, SetScoreBlockDebug::enabled,
            ::SetScoreBlockDebug,
        )
    }
}

/** What state a score block is in, for the overview that builders can switch on */
enum class OverviewStatus { OK, NO_RULE, INVALID }

/** One score block of the overview */
data class OverviewEntry(val pos: BlockPos, val powered: Boolean, val status: OverviewStatus) {
    companion object {
        val CODEC: PacketCodec<RegistryByteBuf, OverviewEntry> = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, OverviewEntry::pos,
            PacketCodecs.BOOLEAN, OverviewEntry::powered,
            PacketCodecs.STRING.xmap({ OverviewStatus.valueOf(it) }, { it.name }), OverviewEntry::status,
            ::OverviewEntry,
        )
    }
}

/** The score blocks near the player, sent every half second to a player who switched the overview on */
data class ScoreBlockOverview(val entries: List<OverviewEntry>) : CustomPayload {
    override fun getId(): CustomPayload.Id<ScoreBlockOverview> = ID

    companion object {
        val ID: CustomPayload.Id<ScoreBlockOverview> = CustomPayload.Id(Identifier.of(NAMESPACE, "score_block_overview"))
        val CODEC: PacketCodec<RegistryByteBuf, ScoreBlockOverview> = PacketCodec.tuple(
            OverviewEntry.CODEC.collect(PacketCodecs.toList()), ScoreBlockOverview::entries,
            ::ScoreBlockOverview,
        )
    }
}

/** The player wants the [ScoreBlockOverview], or no longer wants it */
data class SetScoreBlockOverview(val enabled: Boolean) : CustomPayload {
    override fun getId(): CustomPayload.Id<SetScoreBlockOverview> = ID

    companion object {
        val ID: CustomPayload.Id<SetScoreBlockOverview> = CustomPayload.Id(Identifier.of(NAMESPACE, "set_score_block_overview"))
        val CODEC: PacketCodec<RegistryByteBuf, SetScoreBlockOverview> = PacketCodec.tuple(
            PacketCodecs.BOOLEAN, SetScoreBlockOverview::enabled,
            ::SetScoreBlockOverview,
        )
    }
}

/** The player asks for the list of every score block in the loaded chunks of their world */
object RequestScoreBlockList : CustomPayload {
    val ID: CustomPayload.Id<RequestScoreBlockList> = CustomPayload.Id(Identifier.of(NAMESPACE, "request_score_block_list"))
    val CODEC: PacketCodec<RegistryByteBuf, RequestScoreBlockList> = PacketCodec.unit(RequestScoreBlockList)

    override fun getId(): CustomPayload.Id<RequestScoreBlockList> = ID
}

/**
 * One score block of the list. [name] is what the block is called, [objectives] and [operations] (the JSON names) are
 * those of its effects, [description] says what it does.
 */
data class ListedScoreBlock(
    val pos: BlockPos,
    val name: String,
    val powered: Boolean,
    val status: OverviewStatus,
    val objectives: List<String>,
    val operations: List<String>,
    val description: String,
) {
    companion object {
        // Written by hand because a codec tuple holds at most six fields
        private val STATUS = PacketCodecs.STRING.xmap({ OverviewStatus.valueOf(it) }, { it.name })
        private val STRINGS = PacketCodecs.STRING.collect(PacketCodecs.toList())

        val CODEC: PacketCodec<RegistryByteBuf, ListedScoreBlock> = PacketCodec.of(
            { block, buf ->
                BlockPos.PACKET_CODEC.encode(buf, block.pos)
                PacketCodecs.STRING.encode(buf, block.name)
                PacketCodecs.BOOLEAN.encode(buf, block.powered)
                STATUS.encode(buf, block.status)
                STRINGS.encode(buf, block.objectives)
                STRINGS.encode(buf, block.operations)
                PacketCodecs.STRING.encode(buf, block.description)
            },
            { buf ->
                ListedScoreBlock(
                    BlockPos.PACKET_CODEC.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.BOOLEAN.decode(buf),
                    STATUS.decode(buf),
                    STRINGS.decode(buf),
                    STRINGS.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                )
            },
        )
    }
}

/** The score blocks of the player's world, nearest first. [truncated] is true when there were more than the list holds. */
data class ScoreBlockList(val blocks: List<ListedScoreBlock>, val truncated: Boolean) : CustomPayload {
    override fun getId(): CustomPayload.Id<ScoreBlockList> = ID

    companion object {
        val ID: CustomPayload.Id<ScoreBlockList> = CustomPayload.Id(Identifier.of(NAMESPACE, "score_block_list"))
        val CODEC: PacketCodec<RegistryByteBuf, ScoreBlockList> = PacketCodec.tuple(
            ListedScoreBlock.CODEC.collect(PacketCodecs.toList()), ScoreBlockList::blocks,
            PacketCodecs.BOOLEAN, ScoreBlockList::truncated,
            ::ScoreBlockList,
        )
    }
}

/** The editor's objective picker asks which objectives it can offer */
object RequestKnownObjectives : CustomPayload {
    val ID: CustomPayload.Id<RequestKnownObjectives> = CustomPayload.Id(Identifier.of(NAMESPACE, "request_known_objectives"))
    val CODEC: PacketCodec<RegistryByteBuf, RequestKnownObjectives> = PacketCodec.unit(RequestKnownObjectives)

    override fun getId(): CustomPayload.Id<RequestKnownObjectives> = ID
}

/** The objectives that the picker offers, by where the server knows them from */
data class KnownObjectives(
    val inScoreBlocks: List<String>,
    val inScoreboard: List<String>,
    val tracked: List<String>,
) : CustomPayload {
    override fun getId(): CustomPayload.Id<KnownObjectives> = ID

    companion object {
        val ID: CustomPayload.Id<KnownObjectives> = CustomPayload.Id(Identifier.of(NAMESPACE, "known_objectives"))
        val CODEC: PacketCodec<RegistryByteBuf, KnownObjectives> = PacketCodec.tuple(
            PacketCodecs.STRING.collect(PacketCodecs.toList()), KnownObjectives::inScoreBlocks,
            PacketCodecs.STRING.collect(PacketCodecs.toList()), KnownObjectives::inScoreboard,
            PacketCodecs.STRING.collect(PacketCodecs.toList()), KnownObjectives::tracked,
            ::KnownObjectives,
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
