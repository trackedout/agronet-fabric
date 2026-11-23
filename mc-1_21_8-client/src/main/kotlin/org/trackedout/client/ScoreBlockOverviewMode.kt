package org.trackedout.client

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.MinecraftClient
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.lwjgl.glfw.GLFW
import org.trackedout.scoreblock.net.OverviewEntry
import org.trackedout.scoreblock.net.ScoreBlockOverview
import org.trackedout.scoreblock.net.SetScoreBlockOverview

private const val KEY_CATEGORY = "key.categories.agronet-client"

/**
 * The overview of score blocks. While it is on the server keeps telling this client where the score blocks around
 * are, and the client draws a box on each: blue when it is powered, grey when it is not, yellow when it has no rule
 * and red when its rule does not work. The mode is asked for again on every join.
 */
object ScoreBlockOverviewMode {
    private var enabled = false

    @Volatile
    var entries: List<OverviewEntry> = emptyList()
        private set

    lateinit var toggleKey: KeyBinding
        private set

    /** Key bindings must be registered while the client starts, before the game options exist */
    fun registerKey() {
        toggleKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding("key.agronet-client.toggle_score_block_overview", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_U, KEY_CATEGORY),
        )
    }

    fun toggle(client: MinecraftClient) {
        enabled = !enabled
        if (!enabled) {
            entries = emptyList()
        }
        askServer()
        client.inGameHud.setOverlayMessage(Text.literal("Score block overview ${if (enabled) "on" else "off"}").formatted(Formatting.AQUA), false)
    }

    fun askServer() {
        if (ClientPlayNetworking.canSend(SetScoreBlockOverview.ID)) {
            ClientPlayNetworking.send(SetScoreBlockOverview(enabled))
        }
    }

    fun clear() {
        entries = emptyList()
    }

    fun update(overview: ScoreBlockOverview) {
        if (enabled) {
            entries = overview.entries
        }
    }
}
