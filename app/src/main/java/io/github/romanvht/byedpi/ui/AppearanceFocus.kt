package io.github.romanvht.byedpi.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText

/** Restore only unambiguous, stable view identities. Never focus a hidden
 * control or a ranking position that could now belong to another candidate. */
internal object AppearanceFocus {
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private fun unique(root: View, predicate: (View) -> Boolean): View? =
        descendants(root).filter(predicate).take(2).toList().singleOrNull()

    fun capture(root: View, focused: View?): Bundle? {
        val view = focused ?: return null
        val id = view.id.takeIf { it != View.NO_ID && unique(root) { node -> node.id == it } === view }
        val tag = (view.tag as? String)?.takeIf { value ->
            value.length in 1..160 && !value.startsWith("lab-select-") &&
                !value.startsWith("lab-dashboard-rank-") && unique(root) { it.tag == value } === view
        }
        if (id == null && tag == null) return null
        return Bundle().apply {
            if (id != null) putInt("id", id)
            if (tag != null) putString("tag", tag)
            if (view is EditText) {
                putInt("start", view.selectionStart)
                putInt("end", view.selectionEnd)
            }
        }
    }

    fun restore(root: View, state: Bundle): Boolean {
        val tag = state.getString("tag")
        val id = state.getInt("id", View.NO_ID)
        val view = (tag?.let { value -> unique(root) { it.tag == value } }
            ?: id.takeIf { it != View.NO_ID }?.let { value -> unique(root) { it.id == value } }) ?: return false
        if (!view.isShown || !view.isEnabled || !view.isFocusable || !view.requestFocus()) return false
        if (view is EditText && state.containsKey("start")) {
            val length = view.text.length
            val start = state.getInt("start").coerceIn(0, length)
            val end = state.getInt("end").coerceIn(0, length)
            view.setSelection(minOf(start, end), maxOf(start, end))
        }
        return true
    }
}
