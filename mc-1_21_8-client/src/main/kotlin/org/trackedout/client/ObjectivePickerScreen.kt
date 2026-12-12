package org.trackedout.client

import io.wispforest.owo.ui.base.BaseOwoScreen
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
import net.minecraft.client.gui.screen.Screen
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.scoreblock.net.KnownObjectives

private const val PANEL_WIDTH = 400
private const val PANEL_HEIGHT_PERCENT = 85
private const val GAP = 4
private const val MAX_SHOWN = 300

/**
 * Picks the objectives of a score block from the ones the server knows. Three sources can be switched on and off, only
 * the objectives of other score blocks are on at first, and a filter narrows what is shown. [onDone] gets the chosen
 * objectives, the ones that were already chosen first. The editor that opened this screen is shown again afterwards.
 */
class ObjectivePickerScreen(
    private val parent: Screen,
    initial: List<String>,
    private val onDone: (List<String>) -> Unit,
) : BaseOwoScreen<FlowLayout>() {
    private val chosen = LinkedHashSet(initial)
    private var known: KnownObjectives? = null
    private var showScoreBlocks = true
    private var showScoreboard = false
    private var showTracked = false
    private var filter = ""

    private val rows: FlowLayout = Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(GAP)
    private val summary: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }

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
        panel.child(filterBox())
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

    private fun filterBox() =
        Components.textBox(Sizing.fill(), filter).apply {
            setPlaceholder(Text.literal("Objective contains..."))
            onChanged().subscribe { text -> filter = text; showRows() }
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

    /** What the switched on sources offer that the filter lets through */
    private fun matching(): List<String> {
        val objectives = known ?: return emptyList()
        val offered = buildSet {
            if (showScoreBlocks) addAll(objectives.inScoreBlocks)
            if (showScoreboard) addAll(objectives.inScoreboard)
            if (showTracked) addAll(objectives.tracked)
        }
        return offered.filter { it.contains(filter.trim(), ignoreCase = true) }.sorted()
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
        val text = when {
            known == null -> "Loading objectives..."
            matchCount > MAX_SHOWN -> "$matchCount match, the first $MAX_SHOWN are shown. ${chosen.size} chosen."
            else -> "$matchCount match. ${chosen.size} chosen."
        }
        summary.text(Text.literal(text).formatted(Formatting.GRAY))
    }
}
