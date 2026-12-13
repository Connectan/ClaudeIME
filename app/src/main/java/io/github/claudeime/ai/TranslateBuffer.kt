package io.github.claudeime.ai

import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest

/**
 * The keyboard's own little text field used by translation mode. It is an [android.view.inputmethod.InputConnection],
 * so every input path of the IME (kana conversion, romaji, Hangul, Telex, emoji, clipboard …) types into it
 * exactly as it would into the app; the app's field only receives the translation.
 */
class TranslateBuffer(view: View, private val onChange: () -> Unit) : BaseInputConnection(view, true) {
    private val content = SpannableStringBuilder()
    private var batch = 0

    init { Selection.setSelection(content, 0) }

    override fun getEditable(): Editable = content

    val text: String get() = content.toString()
    val selStart: Int get() = Selection.getSelectionStart(content).coerceAtLeast(0)
    val selEnd: Int get() = Selection.getSelectionEnd(content).coerceAtLeast(0)
    val composingStart: Int get() = getComposingSpanStart(content)
    val composingEnd: Int get() = getComposingSpanEnd(content)
    val spanned: CharSequence get() = content

    private fun changed() { if (batch == 0) onChange() }

    override fun beginBatchEdit(): Boolean { batch++; return true }
    override fun endBatchEdit(): Boolean {
        if (batch > 0) batch--
        if (batch == 0) onChange()
        return batch > 0
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean =
        super.commitText(text, newCursorPosition).also { changed() }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean =
        super.setComposingText(text, newCursorPosition).also { changed() }

    override fun finishComposingText(): Boolean = super.finishComposingText().also { changed() }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        super.deleteSurroundingText(beforeLength, afterLength).also { changed() }

    override fun setSelection(start: Int, end: Int): Boolean = super.setSelection(start, end).also { changed() }

    override fun setComposingRegion(start: Int, end: Int): Boolean = super.setComposingRegion(start, end).also { changed() }

    /** DEL and the arrow keys are applied to the buffer directly (there is no real view behind it). */
    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val s = selStart; val e = selEnd
        val extend = event.isShiftPressed
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> when {
                e > s -> { content.delete(s, e); Selection.setSelection(content, s) }
                s > 0 -> {
                    val from = Character.offsetByCodePoints(content, s, -1)
                    content.delete(from, s); Selection.setSelection(content, from)
                }
            }
            KeyEvent.KEYCODE_FORWARD_DEL -> if (e > s) { content.delete(s, e) } else if (s < content.length) {
                content.delete(s, Character.offsetByCodePoints(content, s, 1))
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                val p = if (!extend && e > s) s else if (e > 0) Character.offsetByCodePoints(content, e, -1) else 0
                if (extend) Selection.setSelection(content, s, p) else Selection.setSelection(content, p)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val p = if (!extend && e > s) e else if (e < content.length) Character.offsetByCodePoints(content, e, 1) else e
                if (extend) Selection.setSelection(content, s, p) else Selection.setSelection(content, p)
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_MOVE_HOME ->
                if (extend) Selection.setSelection(content, 0, e) else Selection.setSelection(content, 0)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MOVE_END ->
                if (extend) Selection.setSelection(content, s, content.length) else Selection.setSelection(content, content.length)
            else -> return true
        }
        changed()
        return true
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText = ExtractedText().apply {
        text = content.toString()
        startOffset = 0
        partialStartOffset = -1
        partialEndOffset = -1
        selectionStart = selStart
        selectionEnd = selEnd
    }

    override fun performContextMenuAction(id: Int): Boolean {
        if (id == android.R.id.selectAll) { Selection.setSelection(content, 0, content.length); changed(); return true }
        return false
    }

    override fun performEditorAction(actionCode: Int): Boolean = true

    fun clear() {
        removeComposingSpans(content)
        content.clear()
        Selection.setSelection(content, 0)
        changed()
    }
}
