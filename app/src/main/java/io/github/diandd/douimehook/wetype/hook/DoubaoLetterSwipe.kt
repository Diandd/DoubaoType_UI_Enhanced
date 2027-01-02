package io.github.diandd.douimehook.wetype.hook

import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.diandd.douimehook.wetype.settings.SwipeAction
import io.github.diandd.douimehook.wetype.settings.SwipeLayout
import io.github.diandd.douimehook.wetype.settings.SwipeBinding
import io.github.diandd.douimehook.wetype.settings.SwipeShortcuts
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.HookEnvironment
import java.lang.ref.WeakReference

// Unlike deletion history, shortcuts never retain surrounding text. Support
// ordinary text fields including URLs, while respecting private input modes.
internal fun letterShortcutsAllowed(type: Int, options: Int): Boolean {
    if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT ||
        options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
    return when (type and InputType.TYPE_MASK_VARIATION) {
        InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> false
        else -> true
    }
}

internal class DoubaoLetterSwipe {
    private class Press(
        val layout: SwipeLayout,
        val id: Char,
        val face: DoubaoKeyFaces.Face,
        val assigned: SwipeBinding,
        config: SwipeShortcuts,
        val motion: LetterSwipe,
        info: EditorInfo,
        input: InputConnection
    ) {
        val editor = WeakReference(info)
        val connection = WeakReference(input)
        val state = SwipeEditor.forEditor(info)
        private val revision = state.revision
        // Freeze the operation on DOWN. Losing a selection must never turn a cut into Cut all.
        val binding = state.command(config, assigned)
        val hint = state.hint(config, assigned)

        // A selection may collapse or be replaced by the app during a hold.
        fun permits() = state.permits(binding.action, revision)
    }

    private var press: Press? = null
    private var deferred: MotionEvent? = null
    var replaying = false
        private set
    val activeKey get() = press?.takeIf { (deferred != null || it.motion.owned) && !it.motion.cancelled }?.face
    val prompt get() = press?.takeIf { it.motion.visible }?.hint
    val selected get() = press?.motion?.selected == true

    fun clear() {
        press = null
        deferred?.recycle()
        deferred = null
    }

    // An English key may replace the selection on DOWN. ACTION_CANCEL then
    // removes the letter, but cannot restore the selected range or undo history.
    // Retain only the touch until we know whether the native key owns it.
    private fun nativeDown(view: View, host: DoubaoActions, down: Press): Boolean {
        val event = deferred ?: return true
        deferred = null
        try {
            if (!view.isAttachedToWindow || !view.isShown ||
                runCatching { current(host, down) }.getOrNull() == null) return false
            replaying = true
            return view.onTouchEvent(event)
        } finally {
            replaying = false
            event.recycle()
            view.invalidate()
        }
    }

    private fun clearAfterReplay(view: View, host: DoubaoActions, down: Press): Boolean {
        val handled = nativeDown(view, host, down)
        clear()
        return handled
    }

    private fun begin(
        view: View, event: MotionEvent, keys: DoubaoKeyFaces, host: DoubaoActions
    ): Press? {
        val config = WeTypeSettings.readProfilesXposed().shortcuts
        if (!config.enabled) return null
        val key = keys.hit(event.x, event.y) ?: return null
        val label = key.swipeLabel ?: return null
        val layout = host.swipeLayout() ?: return null
        val id = layout.keyFor(label) ?: return null
        val binding = config.bindingsFor(layout)[id] ?: return null
        // Sample composition before the native DOWN. Doubao can start provisional
        // pinyin on contact, which the CANCEL below will roll back on a swipe.
        if (host.secure() || (!host.englishKeyboard() && host.composing())) return null
        val service = host.service() ?: return null
        val editor = service.currentInputEditorInfo ?: return null
        if (!letterShortcutsAllowed(editor.inputType, editor.imeOptions)) return null
        val input = service.currentInputConnection ?: return null
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
        return Press(layout, id, key, binding, config,
            LetterSwipe(event.x, event.y, key.visualHeight.toFloat(), slop), editor, input)
    }

    private fun current(host: DoubaoActions, down: Press): InputConnection? {
        val config = WeTypeSettings.readProfilesXposed().shortcuts
        if (!config.enabled || config.bindingsFor(down.layout)[down.id] != down.assigned ||
            down.state.command(config, down.assigned) != down.binding) return null
        val service = host.service() ?: return null
        val editor = down.editor.get() ?: return null
        val input = down.connection.get() ?: return null
        if (editor !== service.currentInputEditorInfo || input !== service.currentInputConnection ||
            down.state !== SwipeEditor.forEditor(editor) ||
            !letterShortcutsAllowed(editor.inputType, editor.imeOptions) || host.secure() || host.swipeLayout() != down.layout) return null
        return input
    }

    fun touch(
        view: View, event: MotionEvent, keys: DoubaoKeyFaces, host: DoubaoActions,
        cancelHost: (MotionEvent) -> Unit
    ): Boolean {
        if (replaying) return false
        val what = event.actionMasked
        if (what == MotionEvent.ACTION_DOWN) {
            clear()
            val down = runCatching { begin(view, event, keys, host) }.getOrNull() ?: return false
            press = down
            val editor = down.state
            // Grid keys can commit a digit or start a syllable immediately on DOWN.
            // Replay only taps, holds and non-shortcut directions for these keys.
            val action = down.binding.action
            if (!down.layout.grid && editor.known && !editor.selected && !action.wholeField &&
                action != SwipeAction.COPY && action != SwipeAction.CUT &&
                action != SwipeAction.UNDO && action != SwipeAction.REDO) return false
            deferred = MotionEvent.obtain(event)
            keys.cancel()
            view.invalidate()
            // A stationary hold still belongs to Doubao's long-press menu.
            val queued = HookEnvironment.postTracked(view, ViewConfiguration.getLongPressTimeout().toLong()) {
                if (press === down && deferred != null) {
                    clearAfterReplay(view, host, down)
                }
            }
            if (!queued) clear()
            return queued
        }
        val down = press ?: return false
        val motion = down.motion
        if (what == MotionEvent.ACTION_CANCEL) {
            val consumed = motion.owned || deferred != null
            clear()
            if (consumed) view.invalidate()
            return consumed
        }
        if (event.pointerCount != 1) {
            if (!motion.owned) return !clearAfterReplay(view, host, down)
            motion.cancel()
            view.invalidate()
            return true
        }
        if (what != MotionEvent.ACTION_MOVE && what != MotionEvent.ACTION_UP) return motion.owned || deferred != null

        val claimed = motion.owned
        val wasSelected = motion.selected
        motion.move(event.x, event.y, event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout())
        if (!motion.owned) {
            if (motion.native || what == MotionEvent.ACTION_UP) return !clearAfterReplay(view, host, down)
            return deferred != null
        }
        if (!claimed) {
            if (deferred != null) {
                deferred?.recycle()
                deferred = null
            } else {
                val cancel = MotionEvent.obtain(event)
                try {
                    cancel.action = MotionEvent.ACTION_CANCEL
                    cancelHost(cancel)
                } finally {
                    cancel.recycle()
                }
            }
            if (!down.permits() || runCatching { current(host, down) }.getOrNull() == null) motion.cancel()
            keys.cancel()
        }
        if (motion.selected && !wasSelected) host.feedback(view, undo = true)
        if (what == MotionEvent.ACTION_UP) {
            clear()
            if (motion.selected && down.permits() && view.isShown) runCatching {
                current(host, down)?.let { perform(host, it, down) }
            }
        }
        view.invalidate()
        return true
    }

    // Dispatch editing to the active editor. Neither selected text nor clipboard
    // contents are read, cached or logged by the module.
    private fun perform(host: DoubaoActions, input: InputConnection, down: Press) {
        val binding = down.binding
        fun edit(id: Int, change: SwipeAvailability.Edit) {
            if (input.performContextMenuAction(id)) SwipeEditor.expect(change)
        }
        when (binding.action) {
            SwipeAction.SELECT_ALL -> input.performContextMenuAction(android.R.id.selectAll)
            SwipeAction.CUT_ALL, SwipeAction.COPY_ALL -> down.state.wholeField(input, binding.action)
            SwipeAction.COPY -> input.performContextMenuAction(android.R.id.copy)
            SwipeAction.CUT -> edit(android.R.id.cut, SwipeAvailability.Edit.WRITE)
            SwipeAction.PASTE -> edit(android.R.id.paste, SwipeAvailability.Edit.WRITE)
            SwipeAction.UNDO, SwipeAction.REDO -> {
                val action = if (binding.action == SwipeAction.UNDO) SwipeAvailability.Edit.UNDO else SwipeAvailability.Edit.REDO
                if (down.state.history(input, action)) SwipeEditor.expect(action)
            }
            SwipeAction.EMOJI -> host.perform(KeyCommand.EMOJI)
            SwipeAction.CLIPBOARD -> host.openPanel("KEY_CLIPBOARD_HISTORY")
            SwipeAction.PHRASES -> host.openPanel("KEY_COMMON_PHRASE")
            SwipeAction.TEXT -> if (input.commitText(binding.text, 1)) SwipeEditor.expect(SwipeAvailability.Edit.WRITE)
            SwipeAction.HOME, SwipeAction.END -> {
                val code = if (binding.action == SwipeAction.HOME) KeyEvent.KEYCODE_MOVE_HOME else KeyEvent.KEYCODE_MOVE_END
                input.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                input.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
        }
    }
}
