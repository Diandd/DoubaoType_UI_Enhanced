package io.github.diandd.douimehook.wetype.hook

import android.view.inputmethod.InputConnection

/**
 * Editors may group a conversion with subsequent punctuation, or merge
 * the end of an erased spelling with a real deletion. Keep only bounded
 * signatures and positions. Typing never reads back from the editor.
 */
internal class PinyinHistory {
    private data class Form(val start: Int, val end: Int, val signature: Long) {
        val length get() = end - start
    }
    private val forms = ArrayDeque<Form>()
    private var cancelledAt = -1
    private var restored: Form? = null
    private var converted: Form? = null
    private var punctuation = -1
    val hasCancellation get() = cancelledAt >= 0

    private fun signature(text: CharSequence, from: Int, to: Int): Long {
        var value = 0L
        for (i in from until to) value = value * 131 + text[i].code
        return value
    }

    fun record(start: Int, text: String) {
        cancelledAt = -1
        restored = null
        if (text.length !in 1..MAX_LENGTH) return
        val form = Form(start, start + text.length, signature(text, 0, text.length))
        if (form == forms.lastOrNull()) return
        if (forms.size == MAX_FORMS) forms.removeFirst()
        forms.addLast(form)
    }

    fun cancelled(at: Int) {
        cancelledAt = at
        restored = null
        converted = null
    }

    fun candidate(start: Int, text: String) {
        clear()
        if (text.length in 1..MAX_LENGTH) {
            converted = Form(start, start + text.length, signature(text, 0, text.length))
        }
    }

    fun endsAt(position: Int) = converted?.end == position

    fun clear() {
        forms.clear()
        cancelledAt = -1
        restored = null
        converted = null
        punctuation = -1
    }

    private fun match(text: CharSequence, offset: Int, cursor: Int): Form? {
        if (offset < 0 || cursor !in 1..text.length) return null
        return forms.lastOrNull {
            it.end == offset + cursor && it.start >= offset &&
                it.signature == signature(text, it.start - offset, cursor)
        }
    }

    // Android can undo "你好，" straight to "ni hao". For a single trailing
    // punctuation key, undo just that key after checking the exact candidate.
    private fun punctuationStep(input: InputConnection, word: Form, redo: Boolean): Boolean {
        val size = word.length + if (redo) 0 else 1
        val live = input.getSurroundingText(size, 0, 0) ?: return false
        if (live.offset != word.start || live.selectionStart != size || live.selectionEnd != size ||
            live.text.length != size || signature(live.text, 0, word.length) != word.signature) return false
        if (redo) {
            if (!input.commitText(PUNCTUATION[punctuation].toString(), 1)) return false
            punctuation = -1
            return true
        }
        val index = PUNCTUATION.indexOf(live.text.last())
        if (index < 0) return input.performContextMenuAction(android.R.id.undo)
        if (!input.deleteSurroundingText(1, 0)) return false
        punctuation = index
        return true
    }

    // Never issue another native Undo to skip spelling: it can undo real text.
    fun step(input: InputConnection, id: Int, cursor: Int): Boolean {
        converted?.let { word ->
            if (id == android.R.id.undo && cursor == word.end + 1) return punctuationStep(input, word, false)
            if (id == android.R.id.redo && punctuation >= 0) {
                return cursor == word.end && punctuationStep(input, word, true)
            }
        }
        val last = restored
        restored = null
        if (id == android.R.id.redo && last != null) {
            // Trimming a merged deletion replaces the editor's redo item. Only
            // redo the original backspace if the restored range is still exact.
            val live = input.getSurroundingText(last.length, 0, 0) ?: return false
            if (cursor != last.end || live.offset != last.start || live.selectionStart != last.length ||
                live.selectionEnd != live.selectionStart || live.text.length != last.length ||
                signature(live.text, 0, last.length) != last.signature) return false
            return input.deleteSurroundingText(last.length, 0)
        }
        val gap = cancelledAt - cursor
        if (id != android.R.id.undo || cursor < 0 || gap !in 1..DELETE_LIMIT ||
            forms.isEmpty() || !input.beginBatchEdit()) return input.performContextMenuAction(id)
        try {
            if (!input.performContextMenuAction(id)) return false
            val length = forms.maxOf { it.length } + gap
            val result = input.getSurroundingText(length, 0, 0) ?: return true
            if (result.selectionStart != result.selectionEnd || result.offset !in 0..cursor) return true
            val form = match(result.text, result.offset, result.selectionStart) ?: return true
            if (form.start != cancelledAt) return true
            val from = cursor - result.offset
            val recovered = Form(cursor, form.start, signature(result.text, from, from + gap))
            if (input.deleteSurroundingText(form.length, 0)) restored = recovered
            return true
        } finally {
            input.endBatchEdit()
        }
    }

    private companion object {
        const val PUNCTUATION = " ，。？！、；：…,.?!;:"
        const val MAX_LENGTH = 64
        const val MAX_FORMS = 64
    }
}
