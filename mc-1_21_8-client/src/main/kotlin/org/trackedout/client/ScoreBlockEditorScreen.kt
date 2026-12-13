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
private const val OBJECTIVE_FIELD = "objective"

// A pattern can be much longer than the names it makes
private const val MAX_OBJECTIVE_TEXT_LENGTH = 256
private const val ADVANCED_NOTICE =
    "This rule has effects, conditions or limits that this screen does not edit. They are kept when you save. " +
        "Change them with the JSON button."

/**
 * Edits the [ScoreRule] of the score block at [pos]. The screen only builds a rule, the server checks it again before
 * it stores it. Closing it, by saving, cancelling or Escape, goes back to [returnTo] when the list opened the editor.
 *
 * A block has a name, which the list shows, and can change several objectives alike. With one objective, the usual
 * case, the objective is a box to edit in place, which also takes a pattern (`hh.{total,run}.points`). Add opens the
 * picker, where objectives are chosen from the ones the server knows or typed, and with several the objectives are a
 * list. A rule whose effects differ in more than the objective is left to the JSON editor.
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

    // What was typed or picked, a pattern is expanded when the rule is made, see expandedObjectives
    private val objectives = shared?.objectives.orEmpty().toMutableList()
    private val unreadableFields = mutableSetOf<String>()

    private val problemLabel: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private val targetDetails: FlowLayout = Containers.verticalFlow(Sizing.content(), Sizing.content()).gap(ROW_GAP)
    private val objectiveArea: FlowLayout = Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP)
    private val objectivesHeader: LabelComponent = Components.label(Text.empty())
    private val objectivePreview: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private val objectiveRows: FlowLayout = Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP)
    private val objectiveScroll = Containers.verticalScroll(Sizing.fill(), Sizing.fixed(OBJECTIVE_ROW_HEIGHT), objectiveRows)
    private lateinit var nameBox: TextBoxComponent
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
        panel.child(nameRow())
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

    private fun nameRow(): FlowLayout {
        val row = textRow("Name", rule.name) { rule = rule.copy(name = it) }
        nameBox = row.children().filterIsInstance<TextBoxComponent>().first()
        showDefaultName()
        return row
    }

    /** A block without a name is listed by its first objective, which the empty box says */
    private fun showDefaultName() {
        nameBox.setPlaceholder(Text.literal(currentRule().defaultName().ifEmpty { "Unnamed" }))
    }

    private fun objectiveSection(): FlowLayout {
        val add = Components.button(Text.literal("Add")) { openPicker() }
        val header = Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP).apply {
            verticalAlignment(VerticalAlignment.CENTER)
            child(objectivesHeader)
            child(add)
        }

        return Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(ROW_GAP).apply {
            child(header)
            child(objectiveArea)
            fillObjectiveArea()
        }
    }

    /** Shows the objectives after a change that is not typing, which would take the focus from the box */
    private fun showObjectives() {
        fillObjectiveArea()
        showDefaultName()
        showProblem()
    }

    private fun fillObjectiveArea() {
        objectiveArea.clearChildren()
        if (objectives.size <= 1) {
            objectivesHeader.text(Text.literal("Objective"))
            objectiveArea.child(singleObjectiveBox())
            showObjectivePreview()
        } else {
            objectivesHeader.text(Text.literal("Objectives"))
            objectiveArea.child(objectiveScroll)
            fillObjectiveRows()
        }
    }

    private fun singleObjectiveBox(): TextBoxComponent {
        val box = textBoxOfLength(Sizing.fill(), objectives.firstOrNull().orEmpty(), MAX_OBJECTIVE_TEXT_LENGTH)
        box.setPlaceholder(Text.literal("Name or pattern, like hh.{total,run}.points"))
        box.onChanged().subscribe { text ->
            history.record(currentRule(), OBJECTIVE_FIELD)
            objectives.clear()
            if (text.isNotBlank()) {
                objectives.add(text.trim())
            }
            showObjectivePreview()
            showDefaultName()
            showProblem()
        }
        return box
    }

    /** A pattern in the box says which objectives it makes */
    private fun showObjectivePreview() {
        val names = expandedObjectives()
        if (names.size > 1) {
            objectivePreview.text(Text.literal("Makes: ${names.joinToString()}").formatted(Formatting.GRAY))
            if (objectivePreview.parent() == null) objectiveArea.child(objectivePreview)
        } else {
            objectivePreview.remove()
        }
    }

    private fun fillObjectiveRows() {
        objectiveRows.clearChildren()
        objectives.forEach { objectiveRows.child(objectiveRow(it)) }
        objectiveScroll.verticalSizing(Sizing.fixed(objectives.size.coerceAtMost(MAX_VISIBLE_OBJECTIVES) * OBJECTIVE_ROW_HEIGHT))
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

    private fun openPicker() {
        val picker = ObjectivePickerScreen(this, expandedObjectives()) { chosen ->
            history.record(currentRule())
            objectives.clear()
            objectives.addAll(chosen)
            showObjectives()
        }
        client?.setScreen(picker)
        ClientPlayNetworking.send(RequestKnownObjectives)
    }

    private fun expandedObjectives(): List<String> = objectives.flatMap { BraceExpansion.expand(it).names }.distinct()

    /** The rule with the objectives of the form, which is what is saved */
    private fun currentRule(): ScoreRule = if (shared != null) rule.withObjectives(expandedObjectives()) else rule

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
            ?: currentRule().problem()

    private fun showProblem() {
        val problem = currentProblem()
        problemLabel.text(Text.literal(problem.orEmpty()).formatted(Formatting.RED))
        saveButton.active(problem == null)
        undoButton.active(history.canUndo())
    }

    private fun textRow(name: String, value: String, onChange: (String) -> Unit): FlowLayout {
        val box: TextBoxComponent = textBoxOfLength(Sizing.fixed(FIELD_WIDTH), value, RuleNames.MAX_NAME_LENGTH)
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
