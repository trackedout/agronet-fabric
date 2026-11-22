package org.trackedout.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import org.trackedout.scoreblock.ScoreRule
import org.trackedout.scoreblock.net.OpenScoreBlockEditor
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.TestScoreBlock

/** The editor screens for the builders of Tracked Out worlds. The server opens them, see `/score-block edit`. */
object AgronetClient : ClientModInitializer {
    override fun onInitializeClient() {
        PayloadTypeRegistry.playS2C().register(OpenScoreBlockEditor.ID, OpenScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playC2S().register(SaveScoreRule.ID, SaveScoreRule.CODEC)
        PayloadTypeRegistry.playC2S().register(TestScoreBlock.ID, TestScoreBlock.CODEC)

        ClientPlayNetworking.registerGlobalReceiver(OpenScoreBlockEditor.ID) { payload, context ->
            val rule = ScoreRule.fromJson(payload.ruleJson) ?: ScoreRule(objective = "")
            context.client().setScreen(ScoreBlockEditorScreen(payload.pos, rule))
        }
    }
}
