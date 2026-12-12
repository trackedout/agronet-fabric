package org.trackedout.client

import org.trackedout.scoreblock.rule.ScoreRule

/**
 * The rules that an editor had before each change, newest last, so that it can step back. Typing in one field is one
 * step: a change that names the same field as the one before it is not recorded again.
 */
class EditHistory {
    private val before = ArrayDeque<ScoreRule>()
    private var lastField: String? = null

    fun canUndo(): Boolean = before.isNotEmpty()

    /** Remembers [current], which is about to change. [field] names the text field that is being typed in, if any. */
    fun record(current: ScoreRule, field: String? = null) {
        if (field == null || field != lastField) {
            before.addLast(current)
        }
        lastField = field
    }

    /** The rule before the last change, which is no longer remembered */
    fun undo(): ScoreRule? {
        lastField = null
        return before.removeLastOrNull()
    }
}
