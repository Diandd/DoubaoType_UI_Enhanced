package io.github.diandd.douimehook.wetype.hook

import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.diandd.douimehook.wetype.settings.SwipeAction
import io.github.diandd.douimehook.wetype.settings.SwipeBinding
import io.github.diandd.douimehook.wetype.settings.SwipeShortcuts
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.hookAfter
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.xposed.sameAs
import java.lang.reflect.Method
import java.lang.ref.WeakReference

/** Cursor movement alone is not an edit.
 * Android does not expose a remote editor's undo stack, so light those hints only
 * after the editor reports a change following a request from this input session. */
internal class SwipeAvailability(start: Int, end: Int, atTextEnd: Boolean = false) {
    private var a = start
    private var b = end
    val known get() = a >= 0 && b >= 0
    val selected get() = known && a != b
    private var allSelected = selected && minOf(a, b) == 0 && atTextEnd
    var revision = 0L
        private set
    private var undo = false
    private var redo = false
    private var composingAt = -1
    private val pinyin = PinyinHistory()
    enum class Edit { WRITE, LITERAL, BACKSPACE, UNDO, REDO }
    private var pending: Edit? = null
    private var until = 0L

    fun expect(edit: Edit, time: Long) {
        pending = edit
        until = time + 900L
    }

    // Enter can commit the spelling itself, even without moving the cursor.
    // A one-letter syllable and its Chinese candidate can have equal lengths.
    fun onPinyinCommit(value: String?, time: Long) {
        if (composingAt < 0 || value.isNullOrEmpty()) return
        if (value.all { it in 'a'..'z' || it in 'A'..'Z' || it == ' ' || it == '\'' }) {
            expect(Edit.LITERAL, time)
        } else {
            pinyin.candidate(composingAt, value)
        }
    }

    fun update(
        start: Int, end: Int, time: Long, pinyinStart: Int = -1, preedit: String? = null,
        atTextEnd: Boolean = false
    ) {
        val anchor = composingAt
        val composing = pinyinStart >= 0 && start == end && start > pinyinStart
        val full = start != end && minOf(start, end) == 0 && atTextEnd
        if (start == a && end == b && full == allSelected && !composing && anchor < 0) return
        allSelected = full
        revision++
        val previous = if (selected) -1 else a
        val movedBack = start < maxOf(a, b)
        val edit = pending.takeIf { time <= until }
        pending = null
        a = start
        b = end
        composingAt = if (composing) pinyinStart else -1
        if (composing) {
            // The editor can put each intermediate spelling on its native undo
            // stack. An older edit (including Clear) is no longer safe to undo.
            undo = false
            redo = false
            if (anchor != pinyinStart) pinyin.clear()
            if (preedit != null && preedit.length == end - pinyinStart) pinyin.record(pinyinStart, preedit)
            return
        }
        if (!known) {
            undo = false
            redo = false
            pinyin.clear()
            return
        }
        if (anchor >= 0) {
            if (selected || start > anchor) {
                // A candidate replaces the spelling. Only an explicit Latin
                // commit should re-enable Undo at the end of composition.
                undo = !selected && edit == Edit.LITERAL
                if (selected || undo || !pinyin.endsAt(start)) pinyin.clear()
                return
            }
            pinyin.cancelled(anchor)
            // An editor may coalesce the last composing deletion with a
            // backspace over real text. Only the latter is a new edit.
            if (start == anchor) return
        }
        if (edit != Edit.UNDO && edit != Edit.REDO) {
            val appended = edit == Edit.WRITE && !selected && start == previous + 1 && pinyin.endsAt(previous)
            val deleting = edit != null && !selected && movedBack && pinyin.hasCancellation
            if (!appended && !deleting) pinyin.clear()
        }
        when (edit) {
            Edit.WRITE, Edit.LITERAL, Edit.BACKSPACE -> if (!selected && (edit != Edit.BACKSPACE || movedBack)) {
                undo = true
                redo = false
            }
            Edit.UNDO -> { undo = false; redo = true }
            Edit.REDO -> { undo = true; redo = false }
            null -> Unit
        }
    }

    fun command(config: SwipeShortcuts, binding: SwipeBinding): SwipeBinding =
        if (known && composingAt < 0) config.resolve(binding, selected) else binding

    // An explicit Select all looks like a whole-field edit but must use the existing selection.
    fun hint(config: SwipeShortcuts, binding: SwipeBinding): SwipeBinding =
        if (allSelected) binding.forWholeField() else command(config, binding)

    fun permits(action: SwipeAction, startRevision: Long): Boolean = when (action) {
        SwipeAction.CUT_ALL, SwipeAction.COPY_ALL -> known && !selected && composingAt < 0 && startRevision == revision
        SwipeAction.CUT, SwipeAction.COPY, SwipeAction.UNDO, SwipeAction.REDO ->
            startRevision == revision && active(action)
        else -> true
    }

    // Use the editor's own clipboard and undo stack. Remote editors may accept
    // selectAll but leave a partial selection. Check both edges before editing.
    fun wholeField(input: InputConnection, action: SwipeAction) {
        if (!action.wholeField || !known || selected || composingAt >= 0) return
        val start = a
        val end = b
        if (start == 0 && end == 0 && input.getTextAfterCursor(1, 0).isNullOrEmpty()) return
        if (!input.beginBatchEdit()) return
        var cut = false
        try {
            if (!input.performContextMenuAction(android.R.id.selectAll) ||
                input.getTextBeforeCursor(1, 0)?.isEmpty() != true ||
                input.getTextAfterCursor(1, 0)?.isEmpty() != true) return
            if (action == SwipeAction.COPY_ALL) {
                input.performContextMenuAction(android.R.id.copy)
                return
            }
            if (!input.performContextMenuAction(android.R.id.cut)) return
            // A successful cut at offset zero need not cause onUpdateSelection.
            // Collapse any remaining selection before checking for a rejected cut.
            if (!input.setSelection(0, 0) || input.getTextAfterCursor(1, 0)?.isEmpty() != true) return
            cut = true
            a = 0
            b = 0
            revision++
            pending = null
            pinyin.clear()
            undo = true
            redo = false
        } finally {
            try {
                if (!cut) input.setSelection(start, end)
            } finally {
                input.endBatchEdit()
            }
        }
    }

    fun history(input: InputConnection, action: Edit): Boolean {
        val id = if (action == Edit.UNDO) android.R.id.undo else android.R.id.redo
        return pinyin.step(input, id, if (known && !selected) a else -1)
    }

    fun active(action: SwipeAction): Boolean = known && when (action) {
        SwipeAction.CUT_ALL, SwipeAction.COPY_ALL -> a > 0 || b > 0
        SwipeAction.CUT, SwipeAction.COPY -> selected
        SwipeAction.SELECT_ALL -> a > 0 && !selected
        SwipeAction.UNDO -> undo
        SwipeAction.REDO -> redo
        else -> false
    }
}

internal object SwipeEditor {
    private var editor = WeakReference<EditorInfo>(null)
    private var state: SwipeAvailability? = null

    fun reset() {
        editor.clear()
        state = null
    }

    fun forEditor(info: EditorInfo): SwipeAvailability {
        state?.takeIf { editor.get() === info }?.let { return it }
        editor = WeakReference(info)
        val start = info.initialSelStart
        val end = info.initialSelEnd
        val atEnd = start != end && minOf(start, end) == 0 && letterShortcutsAllowed(info.inputType, info.imeOptions) &&
            info.getInitialTextAfterCursor(1, 0)?.isEmpty() == true
        return SwipeAvailability(start, end, atEnd).also { state = it }
    }

    fun expect(edit: SwipeAvailability.Edit) {
        state?.expect(edit, SystemClock.uptimeMillis())
    }

    // Pinyin candidates, symbols and hardware-style deletion can skip the public
    // interface. Match the direct writers in both 1.5.11 and 1.5.13 by signature.
    private fun Method.writesText(): Boolean {
        val p = parameterTypes
        val int = Integer.TYPE
        val string = String::class.java
        return when (name) {
            "commitText", "setComposingText" -> p.sameAs(CharSequence::class.java, int)
            "deleteSurroundingText", "deleteSurroundingTextInCodePoints" -> p.sameAs(int, int)
            "c" -> p.size == 2 && p[0] == string && !p[1].isPrimitive
            "h" -> p.sameAs(int, CharSequence::class.java, string, java.lang.Boolean.TYPE)
            "i" -> p.sameAs(string)
            "k" -> p.sameAs(int, string, string)
            "I", "K" -> p.sameAs(android.text.SpannableString::class.java)
            else -> false
        }
    }

    fun install(host: DoubaoActions?, refresh: () -> Unit) {
        val service = loadClassOrNull("com.bytedance.android.doubaoime.ImeService") ?: return
        for (method in service.declaredMethods) {
            when (method.name) {
                "onStartInput", "onFinishInput" -> method.hookAfter { reset() }
                "onUpdateSelection" -> if (method.parameterCount == 6) method.hookAfter { p ->
                    val ime = p.thisObject as? InputMethodService ?: return@hookAfter
                    val info = ime.currentInputEditorInfo ?: return@hookAfter
                    if (!letterShortcutsAllowed(info.inputType, info.imeOptions) ||
                        !WeTypeSettings.readProfilesXposed().shortcuts.enabled) return@hookAfter reset()
                    val from = p[4] as Int
                    val to = p[5] as Int
                    val preedit = if (from >= 0 && to > from && to == p[3] && host?.secure() == false)
                        host.pinyinPreedit() else null
                    val start = p[2] as Int
                    val end = p[3] as Int
                    // Only check the far edge for selections touching offset zero. Never query
                    // the editor from the drawing loop or retain the surrounding text.
                    val atEnd = start != end && minOf(start, end) == 0 && host?.secure() == false &&
                        runCatching { ime.currentInputConnection?.getTextAfterCursor(1, 0)?.isEmpty() }.getOrNull() == true
                    forEditor(info).update(start, end, SystemClock.uptimeMillis(),
                        if (preedit != null) from else -1, preedit, atEnd)
                    refresh()
                }
            }
        }
        // Only distinguish explicit Latin commits during an in-editor pinyin span.
        // Keep no committed text and make no additional calls to the editor.
        loadClassOrNull(DoubaoActions.JNI)?.declaredMethods?.singleOrNull {
            it.name == "commitWithHostPinyin" && it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterCount == 5 && it.parameterTypes[1] == String::class.java
        }?.hookAfter { p ->
            if (p.result == true) state?.onPinyinCommit(p[1] as? String, SystemClock.uptimeMillis())
        }
        // Observe successful operations in Doubao's own editor adapter. Never inspect
        // text arguments or hook other apps / the system InputConnection.
        val wrapper = loadClassOrNull("com.bytedance.android.input.editor.InputConnectionWrapper") ?: return
        for (method in wrapper.declaredMethods) {
            when {
                method.returnType.name == wrapper.name + "\$RangeCommitResult" &&
                    method.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE, CharSequence::class.java, java.lang.Boolean.TYPE) ->
                    method.hookAfter { p -> if (p.result != null) expect(SwipeAvailability.Edit.WRITE) }
                method.returnType != Boolean::class.javaPrimitiveType -> continue
                method.writesText() -> method.hookAfter { p ->
                    if (p.result == true) expect(SwipeAvailability.Edit.WRITE)
                }
                method.name == "sendKeyEvent" -> method.hookAfter { p ->
                    val key = p[0] as? KeyEvent ?: return@hookAfter
                    if (p.result == true && key.action == KeyEvent.ACTION_DOWN &&
                        (key.keyCode == KeyEvent.KEYCODE_DEL || key.isPrintingKey)) expect(SwipeAvailability.Edit.WRITE)
                }
            }
        }
    }
}
