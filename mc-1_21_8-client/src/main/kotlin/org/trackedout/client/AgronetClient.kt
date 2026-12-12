package org.trackedout.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.minecraft.client.MinecraftClient
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import net.minecraft.util.hit.BlockHitResult
import net.minecraft.util.hit.HitResult
import org.lwjgl.glfw.GLFW
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.net.OpenScoreBlockEditor
import org.trackedout.scoreblock.net.KnownObjectives
import org.trackedout.scoreblock.net.RequestKnownObjectives
import org.trackedout.scoreblock.net.RequestScoreBlockEditor
import org.trackedout.scoreblock.net.RequestScoreBlockList
import org.trackedout.scoreblock.net.ScoreBlockList
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.ScoreBlockOverview
import org.trackedout.scoreblock.net.SetScoreBlockOverview
import org.trackedout.scoreblock.net.ScoreBlockActivity
import org.trackedout.scoreblock.net.SetScoreBlockDebug
import org.trackedout.scoreblock.net.TestScoreBlock

private const val KEY_CATEGORY = "key.categories.agronet-client"

/** The editor screens for the builders of Tracked Out worlds. The server opens them, see `/score-block edit`. */
object AgronetClient : ClientModInitializer {
    private val editKey = KeyBindingHelper.registerKeyBinding(
        KeyBinding("key.agronet-client.edit_score_block", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, KEY_CATEGORY),
    )

    private val listKey = KeyBindingHelper.registerKeyBinding(
        KeyBinding("key.agronet-client.list_score_blocks", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O, KEY_CATEGORY),
    )

    override fun onInitializeClient() {
        ScoreBlockDebugMode.registerKey()
        ScoreBlockOverviewMode.registerKey()
        PayloadTypeRegistry.playS2C().register(OpenScoreBlockEditor.ID, OpenScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockActivity.ID, ScoreBlockActivity.CODEC)
        PayloadTypeRegistry.playC2S().register(SetScoreBlockDebug.ID, SetScoreBlockDebug.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockOverview.ID, ScoreBlockOverview.CODEC)
        PayloadTypeRegistry.playC2S().register(SetScoreBlockOverview.ID, SetScoreBlockOverview.CODEC)
        PayloadTypeRegistry.playC2S().register(RequestScoreBlockEditor.ID, RequestScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playC2S().register(SaveScoreRule.ID, SaveScoreRule.CODEC)
        PayloadTypeRegistry.playC2S().register(TestScoreBlock.ID, TestScoreBlock.CODEC)
        PayloadTypeRegistry.playC2S().register(RequestScoreBlockList.ID, RequestScoreBlockList.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockList.ID, ScoreBlockList.CODEC)
        PayloadTypeRegistry.playC2S().register(RequestKnownObjectives.ID, RequestKnownObjectives.CODEC)
        PayloadTypeRegistry.playS2C().register(KnownObjectives.ID, KnownObjectives.CODEC)

        ClientPlayNetworking.registerGlobalReceiver(OpenScoreBlockEditor.ID) { payload, context ->
            val rule = ScoreRule.fromJson(payload.ruleJson) ?: ScoreRule(objective = "")
            val client = context.client()
            val list = client.currentScreen as? ScoreBlockListScreen
            client.setScreen(ScoreBlockEditorScreen(payload.pos, rule, list))
        }

        ClientPlayNetworking.registerGlobalReceiver(ScoreBlockList.ID) { payload, context ->
            val client = context.client()
            val list = client.currentScreen as? ScoreBlockListScreen
            if (list == null) client.setScreen(ScoreBlockListScreen(payload)) else list.update(payload)
        }

        ClientPlayNetworking.registerGlobalReceiver(KnownObjectives.ID) { payload, context ->
            (context.client().currentScreen as? ObjectivePickerScreen)?.update(payload)
        }

        ClientPlayNetworking.registerGlobalReceiver(ScoreBlockActivity.ID) { payload, context ->
            ScoreBlockDebugMode.show(context.client(), payload)
        }
        ClientPlayNetworking.registerGlobalReceiver(ScoreBlockOverview.ID) { payload, _ -> ScoreBlockOverviewMode.update(payload) }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            ScoreBlockOverviewMode.clear()
            ScoreBlockHighlights.clear()
        }
        ClientPlayConnectionEvents.JOIN.register { _, _, _ ->
            ScoreBlockDebugMode.askServer()
            ScoreBlockOverviewMode.askServer()
        }
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ScoreBlockHighlights::render)

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            while (ScoreBlockOverviewMode.toggleKey.wasPressed()) {
                ScoreBlockOverviewMode.toggle(client)
            }
            while (ScoreBlockDebugMode.toggleKey.wasPressed()) {
                ScoreBlockDebugMode.toggle(client)
            }
            while (listKey.wasPressed()) {
                ClientPlayNetworking.send(RequestScoreBlockList)
            }
            while (editKey.wasPressed()) {
                requestEditorForLookedAtBlock(client)
            }
        }
    }

    /** The server decides whether the block is a score block and whether the player may edit it */
    private fun requestEditorForLookedAtBlock(client: MinecraftClient) {
        val target = client.crosshairTarget
        if (target is BlockHitResult && target.type == HitResult.Type.BLOCK) {
            ClientPlayNetworking.send(RequestScoreBlockEditor(target.blockPos))
        }
    }
}
