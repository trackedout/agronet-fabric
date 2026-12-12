package org.trackedout.client

import io.wispforest.owo.ui.base.BaseOwoScreen
import io.wispforest.owo.ui.component.ButtonComponent
import io.wispforest.owo.ui.component.Components
import io.wispforest.owo.ui.component.LabelComponent
import io.wispforest.owo.ui.component.TextBoxComponent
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
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.TestScoreBlock

private const val PANEL_WIDTH = 400
private const val FIELD_WIDTH = 180
private const val ROW_GAP = 4
private const val ADVANCED_NOTICE =
    "This rule has effects, conditions or limits that this screen does not edit. They are kept when you save. " +
        "Change them with the JSON button."

/**
 * Edits the [ScoreRule] of the score block at [pos]. The screen only builds a rule, the server checks it again before
 * it stores it. Closing it, by saving, cancelling or Escape, goes back to [returnTo] when the list opened the editor.
 */
class ScoreBlockEditorScreen(
    private val pos: BlockPos,
    initial: ScoreRule,
    private val returnTo: ScoreBlockListScreen? = null,
) : BaseOwoScreen<FlowLayout>() {
    private var rule = initial
    private val unreadableFields = mutableSetOf<String>()

    private val problemLabel: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private val targetDetails: FlowLayout = Containers.verticalFlow(Sizing.content(), Sizing.content()).gap(ROW_GAP)
    private lateinit var saveButton: ButtonComponent

    override fun createAdapter(): OwoUIAdapter<FlowLayout> = OwoUIAdapter.create(this, Containers::verticalFlow)

    override fun close() {
        returnTo?.reopen() ?: super.close()
    }

    override fun build(root: FlowLayout) {
        root.surface(Surface.VANILLA_TRANSLUCENT)
            .horizontalAlignment(HorizontalAlignment.CENTER)
            .verticalAlignment(VerticalAlignment.CENTER)

        val panel = Containers.verticalFlow(Sizing.fixed(PANEL_WIDTH), Sizing.content())
        panel.gap(ROW_GAP)
        panel.padding(Insets.of(10))
        panel.surface(Surface.DARK_PANEL)

        panel.child(Components.label(Text.literal("Score block").formatted(Formatting.BOLD)))
        if (rule.effects.isEmpty()) {
            addSingleEffectRows(panel)
        }
        panel.child(numberRow("Cooldown (ticks)", rule.cooldownTicks, "cooldown") { rule = rule.copy(cooldownTicks = it) })
        panel.child(checkboxRow("Synced to the database", rule.track) { rule = rule.copy(track = it) })
        if (rule.hasAdvancedFields()) {
            panel.child(Components.label(Text.literal(ADVANCED_NOTICE).formatted(Formatting.GRAY)).horizontalSizing(Sizing.fill()))
        }
        panel.child(problemLabel)
        panel.child(buttons())

        root.child(panel)
        showTargetDetails()
        showProblem()
    }

    private fun addSingleEffectRows(panel: FlowLayout) {
        panel.child(textRow("Objective", rule.objective) { rule = rule.copy(objective = it) })
        panel.child(dropdownRow("Operation", ScoreOperation.entries.filter { !it.needsSource }, rule.operation, ScoreOperation::label) { rule = rule.copy(operation = it) })
        panel.child(numberRow("Amount", rule.amount, "amount") { rule = rule.copy(amount = it) })
        panel.child(dropdownRow("Credits", ScoreTarget.entries.filter { it != ScoreTarget.SELECTOR }, rule.target, ScoreTarget::label) { rule = rule.copy(target = it); showTargetDetails() })
        panel.child(targetDetails)
    }

    private fun buttons(): FlowLayout {
        saveButton = Components.button(Text.literal("Save")) { save(); close() }
        val saveAndTest = Components.button(Text.literal("Save and fire")) { save(); ClientPlayNetworking.send(TestScoreBlock(pos)) }
        val asJson = Components.button(Text.literal("JSON")) { client?.setScreen(ScoreBlockJsonEditorScreen(pos, rule, returnTo)) }
        val close = Components.button(Text.literal("Cancel")) { close() }
        return Containers.horizontalFlow(Sizing.content(), Sizing.content()).gap(ROW_GAP).apply {
            child(saveButton)
            child(saveAndTest)
            child(asJson)
            child(close)
        }
    }

    private fun save() {
        if (currentProblem() == null) {
            ClientPlayNetworking.send(SaveScoreRule(pos, rule.toJson()))
        }
    }

    private fun showTargetDetails() {
        targetDetails.clearChildren()
        when (rule.target) {
            ScoreTarget.NEARBY_PLAYERS, ScoreTarget.NEAREST_PLAYER -> targetDetails.child(numberRow("Radius (blocks)", rule.radius, "radius") { rule = rule.copy(radius = it) })
            ScoreTarget.HOLDER -> targetDetails.child(textRow("Holder", rule.holder) { rule = rule.copy(holder = it) })
            else -> Unit
        }
        showProblem()
    }

    private fun currentProblem(): String? = unreadableFields.firstOrNull()?.let { "$it must be a whole number" } ?: rule.problem()

    private fun showProblem() {
        val problem = currentProblem()
        problemLabel.text(Text.literal(problem ?: rule.summary()).formatted(if (problem == null) Formatting.GREEN else Formatting.RED))
        saveButton.active(problem == null)
    }

    private fun textRow(name: String, value: String, onChange: (String) -> Unit): FlowLayout {
        val box: TextBoxComponent = Components.textBox(Sizing.fixed(FIELD_WIDTH), value)
        box.onChanged().subscribe { text -> onChange(text); showProblem() }
        return row(name, box)
    }

    private fun numberRow(name: String, value: Int, key: String, onChange: (Int) -> Unit): FlowLayout {
        val box: TextBoxComponent = Components.textBox(Sizing.fixed(FIELD_WIDTH), value.toString())
        box.onChanged().subscribe { text ->
            val number = text.toIntOrNull()
            if (number == null) {
                unreadableFields.add(key)
            } else {
                unreadableFields.remove(key)
                onChange(number)
            }
            showProblem()
        }
        return row(name, box)
    }

    private fun <T> dropdownRow(name: String, options: List<T>, current: T, label: (T) -> String, onChange: (T) -> Unit): FlowLayout {
        val dropdown = optionDropdown(options, current, label) { onChange(it); showProblem() }
        dropdown.horizontalSizing(Sizing.fixed(FIELD_WIDTH))
        return row(name, dropdown)
    }

    private fun checkboxRow(name: String, checked: Boolean, onChange: (Boolean) -> Unit): FlowLayout {
        val box = Components.checkbox(Text.literal(name)).checked(checked)
        box.onChanged { value -> onChange(value); showProblem() }
        return Containers.horizontalFlow(Sizing.content(), Sizing.content()).apply { child(box) }
    }

    private fun row(name: String, control: io.wispforest.owo.ui.core.Component): FlowLayout =
        Containers.horizontalFlow(Sizing.fill(), Sizing.content()).apply {
            verticalAlignment(VerticalAlignment.CENTER)
            child(Components.label(Text.literal(name)).horizontalSizing(Sizing.fixed(PANEL_WIDTH - FIELD_WIDTH - 20)))
            child(control)
        }
}

private fun ScoreOperation.label() = jsonName

private fun ScoreTarget.label() = when (this) {
    ScoreTarget.CLAIM_OWNER -> "Claim owner"
    ScoreTarget.RUN_PLAYERS -> "Run players"
    ScoreTarget.NEARBY_PLAYERS -> "Nearby players"
    ScoreTarget.HOLDER -> "Named holder"
    ScoreTarget.NEAREST_PLAYER -> "Nearest player"
    ScoreTarget.SELECTOR -> "Selected players"
}
