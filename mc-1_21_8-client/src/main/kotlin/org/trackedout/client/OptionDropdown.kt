package org.trackedout.client

import io.wispforest.owo.ui.component.ButtonComponent
import io.wispforest.owo.ui.component.Components
import io.wispforest.owo.ui.component.DropdownComponent
import io.wispforest.owo.ui.container.FlowLayout
import net.minecraft.client.MinecraftClient
import net.minecraft.text.Text

private const val ARROW = " \u25BC"

/**
 * A button that shows the chosen option and opens a menu with all of [options] under itself. The menu closes when an
 * option is picked or when the player clicks elsewhere. [onSelect] gets the picked option.
 */
fun <T> optionDropdown(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
): ButtonComponent {
    val button = Components.button(Text.literal(label(selected) + ARROW)) { }
    button.onPress {
        val screen = MinecraftClient.getInstance().currentScreen ?: return@onPress
        DropdownComponent.openContextMenu(
            screen,
            button.root() as FlowLayout,
            { root, menu -> root.child(menu) },
            button.x().toDouble(),
            (button.y() + button.height()).toDouble(),
        ) { menu ->
            options.forEach { option ->
                menu.button(Text.literal(label(option))) {
                    button.message = Text.literal(label(option) + ARROW)
                    menu.remove()
                    onSelect(option)
                }
            }
        }
    }
    return button
}
