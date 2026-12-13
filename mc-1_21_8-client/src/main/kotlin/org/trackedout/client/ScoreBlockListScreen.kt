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
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.scoreblock.net.ListedScoreBlock
import org.trackedout.scoreblock.net.OverviewStatus
import org.trackedout.scoreblock.net.RequestScoreBlockEditor
import org.trackedout.scoreblock.net.RequestScoreBlockList
import org.trackedout.scoreblock.net.ScoreBlockList
import org.trackedout.scoreblock.rule.ScoreOperation

private const val PANEL_WIDTH = 460
private const val PANEL_HEIGHT_PERCENT = 85
private const val FIELD_WIDTH = 150
private const val EDIT_BUTTON_WIDTH = 40
private const val GAP = 4
private const val ANY_TYPE = "any"
private const val MAX_FILTER_LENGTH = 128

/**
 * Every score block of the world as a list, to find one by its objective or by what kind of change it makes and to
 * edit it from anywhere. The filters and the scrolling stay as they are while an editor is open: the editors that
 * this screen opens come back to it with [reopen], which also asks the server for the list again because the editor
 * may have changed a block.
 */
class ScoreBlockListScreen(private var blocks: ScoreBlockList) : BaseOwoScreen<FlowLayout>() {
    private var textFilter = ""
    private var typeFilter: String = ANY_TYPE

    private val rows: FlowLayout = Containers.verticalFlow(Sizing.fill(), Sizing.content()).gap(GAP)
    private val countLabel: LabelComponent = Components.label(Text.empty()).apply { horizontalSizing(Sizing.fill()) }

    override fun createAdapter(): OwoUIAdapter<FlowLayout> = OwoUIAdapter.create(this, Containers::verticalFlow)

    override fun build(root: FlowLayout) {
        root.surface(Surface.VANILLA_TRANSLUCENT)
            .horizontalAlignment(HorizontalAlignment.CENTER)
            .verticalAlignment(VerticalAlignment.CENTER)

        val panel = Containers.verticalFlow(Sizing.fixed(PANEL_WIDTH), Sizing.fill(PANEL_HEIGHT_PERCENT))
        panel.gap(GAP)
        panel.padding(Insets.of(10))
        panel.surface(Surface.DARK_PANEL)

        panel.child(Components.label(Text.literal("Score blocks").formatted(Formatting.BOLD)))
        panel.child(filterRow())
        panel.child(countLabel)
        panel.child(Containers.verticalScroll(Sizing.fill(), Sizing.expand(), rows))
        panel.child(Components.button(Text.literal("Close")) { close() })

        root.child(panel)
        showRows()
    }

    /** Called when an editor that this screen opened is done. The same screen comes back, so the filters stay. */
    fun reopen() {
        client?.setScreen(this)
        ClientPlayNetworking.send(RequestScoreBlockList)
    }

    fun update(newBlocks: ScoreBlockList) {
        blocks = newBlocks
        showRows()
    }

    private fun filterRow(): FlowLayout {
        val textBox = textBoxOfLength(Sizing.fixed(FIELD_WIDTH), textFilter, MAX_FILTER_LENGTH)
        textBox.setPlaceholder(Text.literal("Name or objective contains..."))
        textBox.onChanged().subscribe { text -> textFilter = text; showRows() }

        val types = listOf(ANY_TYPE) + ScoreOperation.entries.map { it.jsonName }
        val type = optionDropdown(types, typeFilter, { if (it == ANY_TYPE) "Any type" else it }) { typeFilter = it; showRows() }
        type.horizontalSizing(Sizing.fixed(FIELD_WIDTH))

        return Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(GAP).apply {
            child(textBox)
            child(type)
        }
    }

    private fun matches(block: ListedScoreBlock): Boolean {
        val wanted = textFilter.trim()
        val textMatches = wanted.isEmpty() || (block.objectives + block.name).any { it.contains(wanted, ignoreCase = true) }
        val typeMatches = typeFilter == ANY_TYPE || typeFilter in block.operations
        return textMatches && typeMatches
    }

    private fun showRows() {
        val shown = blocks.blocks.filter(::matches)
        rows.clearChildren()
        shown.forEach { rows.child(row(it)) }

        val cut = if (blocks.truncated) " The list is cut off, the farthest blocks are missing." else ""
        countLabel.text(Text.literal("${shown.size} of ${blocks.blocks.size} score blocks in loaded chunks.$cut").formatted(Formatting.GRAY))
    }

    private fun row(block: ListedScoreBlock): FlowLayout {
        val pos = block.pos
        val power = if (block.powered) " (powered)" else ""
        val name = block.name.ifBlank { "Unnamed" }
        val title = Components.label(Text.literal("$name  ${pos.x} ${pos.y} ${pos.z}  ${distanceTo(block)}$power").formatted(statusColor(block.status)))
        val description = Components.label(Text.literal(block.description).formatted(Formatting.GRAY))

        val text = Containers.verticalFlow(Sizing.expand(), Sizing.content()).apply {
            child(title)
            child(description)
        }
        val edit = Components.button(Text.literal("Edit")) { ClientPlayNetworking.send(RequestScoreBlockEditor(pos)) }
        edit.horizontalSizing(Sizing.fixed(EDIT_BUTTON_WIDTH))

        return Containers.horizontalFlow(Sizing.fill(), Sizing.content()).gap(GAP).apply {
            verticalAlignment(VerticalAlignment.CENTER)
            child(text)
            child(edit)
        }
    }

    private fun distanceTo(block: ListedScoreBlock): String {
        val player = client?.player ?: return ""
        return "${player.pos.distanceTo(block.pos.toCenterPos()).toInt()} m"
    }

    private fun statusColor(status: OverviewStatus) = when (status) {
        OverviewStatus.OK -> Formatting.GREEN
        OverviewStatus.NO_RULE -> Formatting.YELLOW
        OverviewStatus.INVALID -> Formatting.RED
    }
}
