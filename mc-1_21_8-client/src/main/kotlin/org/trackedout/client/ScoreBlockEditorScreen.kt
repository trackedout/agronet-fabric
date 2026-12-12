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
import org.lwjgl.glfw.GLFW
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import org.trackedout.scoreblock.net.RequestKnownObjectives
import org.trackedout.scoreblock.rule.BraceExpansion
import org.trackedout.scoreblock.rule.RuleNames
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.TestScoreBlock

private const val PANEL_WIDTH = 400
private const val FIELD_WIDTH = 180
private const val ROW_GAP = 4
private const val REMOVE_BUTTON_SIZE = 14
private const val OBJECTIVE_ROW_HEIGHT = REMOVE_BUTTON_SIZE + ROW_GAP
private const val MAX_VISIBLE_OBJECTIVES = 6
private const val INPUT_WIDTH = 230
private const val ADVANCED_NOTICE =
    "This rule has effects, conditions or limits that this screen does not edit. They are kept when you save. " +
        "Change them with the JSON button."

/**
 * Edits the [ScoreRule] of the score block at [pos]. The screen only builds a rule, the server checks it again before
 * it stores it. Closing it, by saving, cancelling or Escape, goes back to [returnTo] when the list opened the editor.
 *
 * A block can change several objectives alike. They are added by name or by pattern (`hh.{total,run}.points`) or
 * picked from the objectives that the server knows. A rule whose effects differ in more than the objective is left to
 * the JSON editor.
 *
 * Undo (or Ctrl+Z) steps back through the changes made since the editor opened, a change at a time.
 */
class ScoreBlockEditorScreen(
    private val pos: BlockPos,
    initial: ScoreRule,
    private val returnTo: ScoreBlockListScreen? = null,
    private val history: EditHistory = EditHistory(),
) : BaseOwoScreen<FlowLayout>() {
    private val shared = initial.sharedObjectives()
    private var rule = shared?.rule ?: initial
    private val objectives = shared?.objectives.orEmpty().toMutableList()
    private var pendingObjectives = ""
    private val unreadableFields = mutableSetOf<String>()

    private val problemLabel: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private val targetDetails: FlowLayout = Containers.verticalFlow(Sizing.content(), Sizing.content()).gap(ROW_GAP)
    private val objectiveRows: FlowLayout = Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP)
    private val objectiveScroll = Containers.verticalScroll(Sizing.fill(), Sizing.fixed(OBJECTIVE_ROW_HEIGHT), objectiveRows)
    private val pendingPreview: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private lateinit var objectiveInput: TextBoxComponent
    private lateinit var addButton: ButtonComponent
    private lateinit var saveButton: ButtonComponent
    private lateinit var undoButton: ButtonComponent

    override fun createAdapter(): OwoUIAdapter<FlowLayout> = OwoUIAdapter.create(this, Containers::verticalFlow)

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (hasControlDown() && keyCode == GLFW.GLFW_KEY_Z) {
            undo()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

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
        if (shared != null) {
            addEffectRows(panel)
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

    private fun addEffectRows(panel: FlowLayout) {
        panel.child(objectiveSection())
        panel.child(dropdownRow("Operation", ScoreOperation.entries.filter { !it.needsSource }, rule.operation, ScoreOperation::label) { rule = rule.copy(operation = it) })
        panel.child(numberRow("Amount", rule.amount, "amount") { rule = rule.copy(amount = it) })
        panel.child(dropdownRow("Credits", ScoreTarget.entries.filter { it != ScoreTarget.SELECTOR }, rule.target, ScoreTarget::label) { rule = rule.copy(target = it); showTargetDetails() })
        panel.child(targetDetails)
    }

    private fun objectiveSection(): FlowLayout {
        objectiveInput = Components.textBox(Sizing.fixed(INPUT_WIDTH), "")
        objectiveInput.setPlaceholder(Text.literal("Name or pattern, like hh.{total,run}.points"))
        objectiveInput.onChanged().subscribe { text -> pendingObjectives = text; showProblem() }
        addButton = Components.button(Text.literal("Add")) { addPendingObjectives() }
        val pick = Components.button(Text.literal("Pick...")) { openPicker() }
        val input = Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP).apply {
            child(objectiveInput)
            child(addButton)
            child(pick)
        }

        return Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP).apply {
            child(Components.label(Text.literal("Objectives")))
            child(objectiveScroll)
            child(input)
            child(pendingPreview)
            fillObjectiveRows()
        }
    }

    private fun showObjectives() {
        fillObjectiveRows()
        showProblem()
    }

    private fun fillObjectiveRows() {
        objectiveRows.clearChildren()
        if (objectives.isEmpty()) {
            objectiveRows.child(Components.label(Text.literal("No objectives yet").formatted(Formatting.GRAY)))
        }
        objectives.forEach { objectiveRows.child(objectiveRow(it)) }
        val visibleRows = objectives.size.coerceIn(1, MAX_VISIBLE_OBJECTIVES)
        objectiveScroll.verticalSizing(Sizing.fixed(visibleRows * OBJECTIVE_ROW_HEIGHT))
    }

    private fun objectiveRow(objective: String): FlowLayout {
        val remove = Components.button(Text.literal("x")) { history.record(currentRule()); objectives.remove(objective); showObjectives() }
        remove.sizing(Sizing.fixed(REMOVE_BUTTON_SIZE), Sizing.fixed(REMOVE_BUTTON_SIZE))
        return Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP).apply {
            verticalAlignment(VerticalAlignment.CENTER)
            child(remove)
            child(Components.label(Text.literal(objective)))
        }
    }

    private fun addPendingObjectives() {
        history.record(currentRule())
        pendingNames().filter { it !in objectives }.forEach { objectives.add(it) }
        objectiveInput.setText("")
        pendingObjectives = ""
        showObjectives()
    }

    private fun openPicker() {
        val picker = ObjectivePickerScreen(this, objectives.toList()) { chosen ->
            history.record(currentRule())
            objectives.clear()
            objectives.addAll(chosen)
            showObjectives()
        }
        client?.setScreen(picker)
        ClientPlayNetworking.send(RequestKnownObjectives)
    }

    private fun pendingNames(): List<String> = BraceExpansion.expand(pendingObjectives.trim()).names

    /** Why what was typed cannot be added, or null when it can or nothing was typed */
    private fun pendingProblem(): String? {
        if (pendingObjectives.isBlank()) {
            return null
        }
        val expansion = BraceExpansion.expand(pendingObjectives.trim())
        return expansion.problem ?: expansion.names.firstNotNullOfOrNull { name ->
            RuleNames.objectiveProblem(name)?.let { "\"$name\": $it" }
        }
    }

    /** The rule with the objectives of the list, which is what is saved */
    private fun currentRule(): ScoreRule = if (shared != null) rule.withObjectives(objectives) else rule

    private fun buttons(): FlowLayout {
        saveButton = Components.button(Text.literal("Save")) { save(); close() }
        val saveAndTest = Components.button(Text.literal("Save and fire")) { save(); ClientPlayNetworking.send(TestScoreBlock(pos)) }
        undoButton = Components.button(Text.literal("Undo")) { undo() }
        val asJson = Components.button(Text.literal("JSON")) { client?.setScreen(ScoreBlockJsonEditorScreen(pos, currentRule(), returnTo)) }
        val close = Components.button(Text.literal("Cancel")) { close() }
        return Containers.horizontalFlow(Sizing.content(), Sizing.content()).gap(ROW_GAP).apply {
            child(saveButton)
            child(saveAndTest)
            child(undoButton)
            child(asJson)
            child(close)
        }
    }

    /** Opens the editor again with the rule from before the last change, which puts every field back */
    private fun undo() {
        val previous = history.undo() ?: return
        client?.setScreen(ScoreBlockEditorScreen(pos, previous, returnTo, history))
    }

    private fun save() {
        if (currentProblem() == null) {
            ClientPlayNetworking.send(SaveScoreRule(pos, currentRule().toJson()))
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

    private fun currentProblem(): String? =
        unreadableFields.firstOrNull()?.let { "$it must be a whole number" }
            ?: pendingProblem()
            ?: unaddedTextProblem()
            ?: currentRule().problem()

    private fun unaddedTextProblem(): String? =
        if (pendingObjectives.isBlank()) null else "Press Add to use what you typed, or clear it"

    private fun showProblem() {
        val problem = currentProblem()
        problemLabel.text(Text.literal(problem.orEmpty()).formatted(Formatting.RED))
        saveButton.active(problem == null)
        undoButton.active(history.canUndo())
        if (shared != null) {
            showPendingPreview()
        }
    }

    private fun showPendingPreview() {
        val addable = pendingObjectives.isNotBlank() && pendingProblem() == null
        addButton.active(addable)
        pendingPreview.text(Text.literal(if (addable) "Adds: ${pendingNames().joinToString()}" else "").formatted(Formatting.GRAY))
    }

    private fun textRow(name: String, value: String, onChange: (String) -> Unit): FlowLayout {
        val box: TextBoxComponent = Components.textBox(Sizing.fixed(FIELD_WIDTH), value)
        box.onChanged().subscribe { text -> history.record(currentRule(), name); onChange(text); showProblem() }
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
                history.record(currentRule(), key)
                onChange(number)
            }
            showProblem()
        }
        return row(name, box)
    }

    private fun <T> dropdownRow(name: String, options: List<T>, current: T, label: (T) -> String, onChange: (T) -> Unit): FlowLayout {
        val dropdown = optionDropdown(options, current, label) { history.record(currentRule()); onChange(it); showProblem() }
        dropdown.horizontalSizing(Sizing.fixed(FIELD_WIDTH))
        return row(name, dropdown)
    }

    private fun checkboxRow(name: String, checked: Boolean, onChange: (Boolean) -> Unit): FlowLayout {
        val box = Components.checkbox(Text.literal(name)).checked(checked)
        box.onChanged { value -> history.record(currentRule()); onChange(value); showProblem() }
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
