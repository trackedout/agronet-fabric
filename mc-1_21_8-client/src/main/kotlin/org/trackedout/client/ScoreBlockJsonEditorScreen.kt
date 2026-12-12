package org.trackedout.client

import io.wispforest.owo.ui.base.BaseOwoScreen
import io.wispforest.owo.ui.component.ButtonComponent
import io.wispforest.owo.ui.component.Components
import io.wispforest.owo.ui.component.LabelComponent
import io.wispforest.owo.ui.container.Containers
import io.wispforest.owo.ui.container.FlowLayout
import io.wispforest.owo.ui.core.HorizontalAlignment
import io.wispforest.owo.ui.core.Insets
import io.wispforest.owo.ui.core.OwoUIAdapter
import io.wispforest.owo.ui.core.Sizing
import io.wispforest.owo.ui.core.Surface
import io.wispforest.owo.ui.core.VerticalAlignment
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.TestScoreBlock
import org.trackedout.scoreblock.rule.ScoreRule

private const val PANEL_WIDTH = 400
private const val TEXT_HEIGHT = 200
private const val GAP = 4

/**
 * Edits the whole [ScoreRule] of the score block at [pos] as JSON, including the effects, conditions and limits that
 * the form does not show. The server checks the rule again before it stores it. Closing it goes back to [returnTo]
 * when the list opened the editor.
 */
class ScoreBlockJsonEditorScreen(
    private val pos: BlockPos,
    initial: ScoreRule,
    private val returnTo: ScoreBlockListScreen? = null,
) : BaseOwoScreen<FlowLayout>() {
    private var json = initial.toPrettyJson()
    private val statusLabel: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private lateinit var saveButton: ButtonComponent
    private lateinit var formButton: ButtonComponent

    override fun createAdapter(): OwoUIAdapter<FlowLayout> = OwoUIAdapter.create(this, Containers::verticalFlow)

    override fun close() {
        returnTo?.reopen() ?: super.close()
    }

    override fun build(root: FlowLayout) {
        root.surface(Surface.VANILLA_TRANSLUCENT)
            .horizontalAlignment(HorizontalAlignment.CENTER)
            .verticalAlignment(VerticalAlignment.CENTER)

        val panel = Containers.verticalFlow(Sizing.fixed(PANEL_WIDTH), Sizing.content())
        panel.gap(GAP)
        panel.padding(Insets.of(10))
        panel.surface(Surface.DARK_PANEL)

        val text = Components.textArea(Sizing.fill(), Sizing.fixed(TEXT_HEIGHT), json)
        text.onChanged().subscribe { value -> json = value; showStatus() }

        panel.child(Components.label(Text.literal("Score block rule (JSON)").formatted(Formatting.BOLD)))
        panel.child(text)
        panel.child(statusLabel)
        panel.child(buttons())
        root.child(panel)
        showStatus()
    }

    private fun buttons(): FlowLayout {
        saveButton = Components.button(Text.literal("Save")) { if (save()) close() }
        val saveAndTest = Components.button(Text.literal("Save and fire")) { if (save()) ClientPlayNetworking.send(TestScoreBlock(pos)) }
        formButton = Components.button(Text.literal("Form")) { openForm() }
        val close = Components.button(Text.literal("Cancel")) { close() }
        return Containers.horizontalFlow(Sizing.content(), Sizing.content()).gap(GAP).apply {
            child(saveButton)
            child(saveAndTest)
            child(formButton)
            child(close)
        }
    }

    private fun parsed(): ScoreRule? = ScoreRule.fromJson(json)

    private fun problem(): String? {
        val rule = parsed() ?: return "That is not a score block rule in JSON"
        return rule.problem()
    }

    private fun showStatus() {
        val problem = problem()
        val shown = problem ?: parsed()?.summary().orEmpty()
        statusLabel.text(Text.literal(shown).formatted(if (problem == null) Formatting.GREEN else Formatting.RED))
        saveButton.active(problem == null)
        formButton.active(parsed() != null)
    }

    private fun save(): Boolean {
        val rule = parsed()
        if (rule == null || rule.problem() != null) {
            return false
        }
        ClientPlayNetworking.send(SaveScoreRule(pos, rule.toJson()))
        return true
    }

    private fun openForm() {
        parsed()?.let { client?.setScreen(ScoreBlockEditorScreen(pos, it, returnTo)) }
    }
}
