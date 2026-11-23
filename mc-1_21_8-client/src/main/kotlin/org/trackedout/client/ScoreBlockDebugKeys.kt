package org.trackedout.client

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.MinecraftClient
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.lwjgl.glfw.GLFW
import org.trackedout.scoreblock.net.ActivityKind
import org.trackedout.scoreblock.net.ScoreBlockActivity
import org.trackedout.scoreblock.net.SetScoreBlockDebug

private const val KEY_CATEGORY = "key.categories.agronet-client"

/**
 * The debug mode of score blocks. While it is on the server tells this client what every score block does, and the
 * client shows it as a chat line and a highlight on the block. The mode is asked for again on every join.
 */
object ScoreBlockDebugMode {
    private var enabled = false

    lateinit var toggleKey: KeyBinding
        private set

    /** Key bindings must be registered while the client starts, before the game options exist */
    fun registerKey() {
        toggleKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding("key.agronet-client.toggle_score_block_debug", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, KEY_CATEGORY),
        )
    }

    fun toggle(client: MinecraftClient) {
        enabled = !enabled
        askServer()
        if (!enabled) {
            ScoreBlockHighlights.clear()
        }
        client.inGameHud.setOverlayMessage(Text.literal("Score block debug ${if (enabled) "on" else "off"}").formatted(Formatting.AQUA), false)
    }

    fun askServer() {
        if (ClientPlayNetworking.canSend(SetScoreBlockDebug.ID)) {
            ClientPlayNetworking.send(SetScoreBlockDebug(enabled))
        }
    }

    fun show(client: MinecraftClient, activity: ScoreBlockActivity) {
        client.inGameHud.chatHud.addMessage(Text.literal(activity.line()).formatted(colorOf(activity.kind)))
        ScoreBlockHighlights.show(activity.pos, activity.kind)
    }

    private fun colorOf(kind: ActivityKind) = when (kind) {
        ActivityKind.FIRED -> Formatting.GREEN
        ActivityKind.NOT_FIRED -> Formatting.YELLOW
        ActivityKind.SIGNAL_ON, ActivityKind.SIGNAL_OFF -> Formatting.GRAY
    }
}
