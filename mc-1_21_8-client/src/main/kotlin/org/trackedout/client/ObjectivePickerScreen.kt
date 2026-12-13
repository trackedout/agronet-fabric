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
import net.minecraft.client.gui.screen.Screen
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.scoreblock.net.KnownObjectives
import org.trackedout.scoreblock.rule.BraceExpansion
import org.trackedout.scoreblock.rule.RuleNames

private const val PANEL_WIDTH = 400
private const val PANEL_HEIGHT_PERCENT = 85
private const val FILTER_WIDTH = 296
private const val GAP = 4
private const val MAX_SHOWN = 300
private const val MAX_FILTER_LENGTH = 256

/**
 * Picks the objectives of a score block from the ones the server knows. Three sources can be switched on and off, only
 * the objectives of other score blocks are on at first, and the box narrows what is shown. What is typed in the box
 * can also be added as a new objective, as a name or as a pattern like `hh.{total,run}.points`. [onDone] gets the
 * chosen objectives, the ones that were already chosen first. The editor that opened this screen is shown again
 * afterwards.
 */
class ObjectivePickerScreen(
    private val parent: Screen,
    initial: List<String>,
    private val onDone: (List<String>) -> Unit,
) : BaseOwoScreen<FlowLayout>() {
    private val chosen = LinkedHashSet(initial)

    // The objectives that were already chosen and the ones added here, which no source offers
    private val added = LinkedHashSet(initial)
    private var known: KnownObjectives? = null
    private var showScoreBlocks = true
    private var showScoreboard = false
    private var showTracked = false
    private var filter = ""

    private val rows: FlowLayout = Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(GAP)
    private val summary: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }
    private lateinit var filterBox: TextBoxComponent
    private lateinit var addAsNewButton: ButtonComponent

    override fun createAdapter(): OwoUIAdapter<FlowLayout> = OwoUIAdapter.create(this, Containers::verticalFlow)

    override fun close() {
        client?.setScreen(parent)
    }

    override fun build(root: FlowLayout) {
        root.surface(Surface.VANILLA_TRANSLUCENT)
            .horizontalAlignment(HorizontalAlignment.CENTER)
            .verticalAlignment(VerticalAlignment.CENTER)

        val panel = Containers.verticalFlow(Sizing.fixed(PANEL_WIDTH), Sizing.fill(PANEL_HEIGHT_PERCENT))
        panel.gap(GAP)
        panel.padding(Insets.of(10))
        panel.surface(Surface.DARK_PANEL)

        panel.child(Components.label(Text.literal("Pick objectives").formatted(Formatting.BOLD)))
        panel.child(sourceRow())
        panel.child(filterRow())
        panel.child(summary)
        panel.child(Containers.verticalScroll(Sizing.fill(), Sizing.expand(), rows))
        panel.child(bulkButtons())
        panel.child(doneButtons())

        root.child(panel)
        showRows()
    }

    fun update(objectives: KnownObjectives) {
        known = objectives
        showRows()
    }

    private fun sourceRow(): FlowLayout =
        Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(GAP * 2).apply {
            child(sourceBox("Score blocks", showScoreBlocks) { showScoreBlocks = it })
            child(sourceBox("Scoreboard", showScoreboard) { showScoreboard = it })
            child(sourceBox("Tracked", showTracked) { showTracked = it })
        }

    private fun sourceBox(name: String, initial: Boolean, set: (Boolean) -> Unit) =
        Components.checkbox(Text.literal(name)).checked(initial).apply {
            onChanged { value -> set(value); showRows() }
        }

    private fun filterRow(): FlowLayout {
        filterBox = textBoxOfLength(Sizing.fixed(FILTER_WIDTH), filter, MAX_FILTER_LENGTH)
        filterBox.setPlaceholder(Text.literal("Filter, or type a new objective or pattern"))
        filterBox.onChanged().subscribe { text -> filter = text; showRows() }
        addAsNewButton = Components.button(Text.literal("Add as new")) { addTypedAsNew() }

        return Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(GAP).apply {
            child(filterBox)
            child(addAsNewButton)
        }
    }

    private fun bulkButtons(): FlowLayout =
        Containers.horizontalFlow(Sizing.content(), Sizing.content()).gap(GAP).apply {
            child(Components.button(Text.literal("Select all matching")) { chosen.addAll(matching()); showRows() })
            child(Components.button(Text.literal("Deselect matching")) { chosen.removeAll(matching().toSet()); showRows() })
        }

    private fun doneButtons(): FlowLayout =
        Containers.horizontalFlow(Sizing.content(), Sizing.content()).gap(GAP).apply {
            child(Components.button(Text.literal("Done")) { onDone(chosen.toList()); close() })
            child(Components.button(Text.literal("Cancel")) { close() })
        }

    private fun offered(): Set<String> {
        val objectives = known
        return buildSet {
            addAll(added)
            if (objectives != null && showScoreBlocks) addAll(objectives.inScoreBlocks)
            if (objectives != null && showScoreboard) addAll(objectives.inScoreboard)
            if (objectives != null && showTracked) addAll(objectives.tracked)
        }
    }

    private fun everyKnownObjective(): Set<String> {
        val objectives = known
        return added + objectives?.inScoreBlocks.orEmpty() + objectives?.inScoreboard.orEmpty() + objectives?.tracked.orEmpty()
    }

    /** What the switched on sources offer that the filter lets through */
    private fun matching(): List<String> = offered().filter { it.contains(filter.trim(), ignoreCase = true) }.sorted()

    /** The names that the text in the box would add, none when it is empty or cannot be an objective */
    private fun typedNames(): List<String> {
        if (filter.isBlank()) {
            return emptyList()
        }
        val expansion = BraceExpansion.expand(filter.trim())
        val valid = expansion.problem == null && expansion.names.all { RuleNames.objectiveProblem(it) == null }
        return if (valid) expansion.names.filter { it !in chosen } else emptyList()
    }

    private fun addTypedAsNew() {
        val names = typedNames()
        val unknown = everyKnownObjective()
        names.filter { it !in unknown }.forEach { added.add(it) }
        chosen.addAll(names)
        filterBox.setText("")
    }

    private fun showRows() {
        val matches = matching()
        rows.clearChildren()
        matches.take(MAX_SHOWN).forEach { rows.child(row(it)) }
        showSummary(matches.size)
    }

    private fun row(objective: String) =
        Components.checkbox(Text.literal(objective)).checked(objective in chosen).apply {
            onChanged { value ->
                if (value) chosen.add(objective) else chosen.remove(objective)
                showSummary(matching().size)
            }
        }

    private fun showSummary(matchCount: Int) {
        val typed = typedNames()
        addAsNewButton.active(typed.isNotEmpty())
        val text = when {
            known == null -> "Loading objectives..."
            matchCount > MAX_SHOWN -> "$matchCount match, the first $MAX_SHOWN are shown. ${chosen.size} chosen."
            else -> "$matchCount match. ${chosen.size} chosen."
        }
        val adds = if (typed.isEmpty()) "" else " Add as new: ${typed.joinToString()}"
        summary.text(Text.literal(text + adds).formatted(Formatting.GRAY))
    }
}
