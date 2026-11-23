package org.trackedout.scoreblock

import net.minecraft.text.MutableText
import net.minecraft.text.Style
import net.minecraft.text.Text
import net.minecraft.util.Formatting

private const val CODE_PREFIX = '&'

/** Turns text with `&` color codes, such as `&aServed &l{player}`, into chat text. `&&` is a plain `&`. */
object LegacyText {
    fun parse(text: String): MutableText {
        val result = Text.empty()
        var style = Style.EMPTY
        val current = StringBuilder()

        fun flush() {
            if (current.isNotEmpty()) {
                result.append(Text.literal(current.toString()).setStyle(style))
                current.clear()
            }
        }

        var index = 0
        while (index < text.length) {
            val char = text[index]
            val next = text.getOrNull(index + 1)
            val code = next?.let { Formatting.byCode(it) }
            when {
                char == CODE_PREFIX && next == CODE_PREFIX -> {
                    current.append(CODE_PREFIX)
                    index += 2
                }
                char == CODE_PREFIX && code != null -> {
                    flush()
                    style = style.apply(code)
                    index += 2
                }
                else -> {
                    current.append(char)
                    index++
                }
            }
        }
        flush()
        return result
    }

    // A color or reset starts the style over, as it did in the legacy codes
    private fun Style.apply(formatting: Formatting): Style = when {
        formatting == Formatting.RESET -> Style.EMPTY
        formatting.isColor -> Style.EMPTY.withColor(formatting)
        else -> withFormatting(formatting)
    }
}
