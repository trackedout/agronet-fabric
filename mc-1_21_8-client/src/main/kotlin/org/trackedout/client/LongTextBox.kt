package org.trackedout.client

import io.wispforest.owo.ui.component.Components
import io.wispforest.owo.ui.component.TextBoxComponent
import io.wispforest.owo.ui.core.Sizing

/**
 * A text box that holds up to [maxLength] characters. A vanilla text field cuts everything after 32, including the
 * text it starts with, so the limit is raised before the text is set.
 */
fun textBoxOfLength(width: Sizing, text: String, maxLength: Int): TextBoxComponent {
    val box = Components.textBox(width)
    box.setMaxLength(maxLength)
    box.text(text)
    return box
}
