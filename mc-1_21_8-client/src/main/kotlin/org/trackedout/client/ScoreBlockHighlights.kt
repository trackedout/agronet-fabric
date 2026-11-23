package org.trackedout.client

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext
import net.minecraft.client.render.RenderLayer
import net.minecraft.client.render.VertexConsumerProvider
import net.minecraft.client.render.VertexRendering
import net.minecraft.util.Util
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Box
import org.trackedout.scoreblock.net.ActivityKind
import java.util.concurrent.ConcurrentHashMap

private const val HIGHLIGHT_MILLIS = 1200L
private const val SIGNAL_HIGHLIGHT_MILLIS = 400L
private const val OUTLINE_GROWTH = 0.01
private const val FILL_ALPHA = 0.3f

private enum class Tint(val red: Float, val green: Float, val blue: Float) {
    FIRED(0.2f, 1.0f, 0.2f),
    NOT_FIRED(1.0f, 0.7f, 0.1f),
    SIGNAL(0.4f, 0.7f, 1.0f),
}

private data class DrawnBox(val box: Box, val tint: Tint, val strength: Float)

private data class Highlight(val tint: Tint, val startedAt: Long, val lasts: Long)

/** Draws a box that fades out around the score blocks that just did something, see [ScoreBlockDebugKeys] */
object ScoreBlockHighlights {
    private val highlights = ConcurrentHashMap<BlockPos, Highlight>()

    fun show(pos: BlockPos, kind: ActivityKind) {
        val highlight = when (kind) {
            ActivityKind.FIRED -> Highlight(Tint.FIRED, Util.getMeasuringTimeMs(), HIGHLIGHT_MILLIS)
            ActivityKind.NOT_FIRED -> Highlight(Tint.NOT_FIRED, Util.getMeasuringTimeMs(), HIGHLIGHT_MILLIS)
            ActivityKind.SIGNAL_ON, ActivityKind.SIGNAL_OFF -> Highlight(Tint.SIGNAL, Util.getMeasuringTimeMs(), SIGNAL_HIGHLIGHT_MILLIS)
        }
        // A signal arrives just before the fire, which must not be replaced by the signal's weaker highlight
        highlights.merge(pos.toImmutable(), highlight) { old, new -> if (new.tint == Tint.SIGNAL && old.tint != Tint.SIGNAL && isLive(old)) old else new }
    }

    fun clear() = highlights.clear()

    fun render(context: WorldRenderContext) {
        highlights.entries.removeIf { !isLive(it.value) }
        if (highlights.isEmpty()) {
            return
        }

        val consumers = context.consumers() ?: return
        val matrices = context.matrixStack() ?: return
        val camera = context.camera().pos
        val boxes = highlights.map { (pos, highlight) ->
            val strength = 1f - ((Util.getMeasuringTimeMs() - highlight.startedAt).toFloat() / highlight.lasts).coerceIn(0f, 1f)
            DrawnBox(Box(pos).expand(OUTLINE_GROWTH).offset(-camera.x, -camera.y, -camera.z), highlight.tint, strength)
        }

        // Asking for another layer's buffer ends the one before it, so each layer is drawn completely in turn
        val filled = consumers.getBuffer(RenderLayer.getDebugFilledBox())
        boxes.forEach { (box, tint, strength) ->
            VertexRendering.drawFilledBox(matrices, filled, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, tint.red, tint.green, tint.blue, FILL_ALPHA * strength)
        }
        val lines = consumers.getBuffer(RenderLayer.getLines())
        boxes.forEach { (box, tint, strength) ->
            VertexRendering.drawBox(matrices, lines, box, tint.red, tint.green, tint.blue, strength)
        }
        (consumers as? VertexConsumerProvider.Immediate)?.apply {
            draw(RenderLayer.getDebugFilledBox())
            draw(RenderLayer.getLines())
        }
    }

    private fun isLive(highlight: Highlight) = Util.getMeasuringTimeMs() - highlight.startedAt < highlight.lasts
}
