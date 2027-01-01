package io.github.diandd.douimehook.wetype.hook

import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import io.github.diandd.douimehook.wetype.settings.SwipeAction
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.hookAfter
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.xposed.sameAs
import java.lang.reflect.Method
import java.lang.ref.WeakReference

/** Selection offsets and editing signals only. Cursor movement alone is not an edit.
 * Android does not expose a remote editor's undo stack, so light those hints only
 * after the editor reports a change following a request from this input session. */
internal class SwipeAvailability(start: Int, end: Int) {
    private var a = start
    private var b = end
    val known get() = a >= 0 && b >= 0
    val selected get() = known && a != b
    var revision = 0L
        private set
    private var undo = false
    private var redo = false
    enum class Edit { WRITE, BACKSPACE, UNDO, REDO }
    private var pending: Edit? = null
    private var until = 0L

    fun expect(edit: Edit, time: Long) {
        pending = edit
        until = time + 900L
    }

    fun update(start: Int, end: Int, time: Long) {
        if (start == a && end == b) return
        revision++
        val movedBack = start < maxOf(a, b)
        val edit = pending.takeIf { time <= until }
        pending = null
        a = start
        b = end
        if (!known) {
            undo = false
            redo = false
            return
        }
        when (edit) {
            Edit.WRITE, Edit.BACKSPACE -> if (!selected && (edit == Edit.WRITE || movedBack)) {
                undo = true
                redo = false
            }
            Edit.UNDO -> { undo = false; redo = true }
            Edit.REDO -> { undo = true; redo = false }
            null -> Unit
        }
    }

    fun permits(action: SwipeAction, startRevision: Long): Boolean = when (action) {
        SwipeAction.CUT, SwipeAction.COPY -> selected && startRevision == revision
        else -> true
    }

    fun active(action: SwipeAction): Boolean = known && when (action) {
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
        return SwipeAvailability(info.initialSelStart, info.initialSelEnd).also { state = it }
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

    fun install(refresh: () -> Unit) {
        val service = loadClassOrNull("com.bytedance.android.doubaoime.ImeService") ?: return
        for (method in service.declaredMethods) {
            when (method.name) {
                "onStartInput", "onFinishInput" -> method.hookAfter { reset() }
                "onUpdateSelection" -> if (method.parameterCount == 6) method.hookAfter { p ->
                    val info = (p.thisObject as? InputMethodService)?.currentInputEditorInfo ?: return@hookAfter
                    if (!letterShortcutsAllowed(info.inputType, info.imeOptions) ||
                        !WeTypeSettings.readProfilesXposed().shortcuts.enabled) return@hookAfter reset()
                    forEditor(info).update(p[2] as Int, p[3] as Int, SystemClock.uptimeMillis())
                    refresh()
                }
            }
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
