package io.github.diandd.douimehook.wetype.hook

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import java.lang.ref.WeakReference

internal const val DELETE_LIMIT = 256
private const val GUARD = 16
private const val EXPIRE_MS = 10_000L
private const val JOIN_MS = 1_200L

/** A short-lived sample only for a backspace gesture, never a text change listener. */
internal class DeleteSample(val left: String, val right: String, val cursor: Int) {
    fun stamp() = DeleteStamp(cursor, left.takeLast(GUARD).hashCode(), right.hashCode())

    fun removedUntil(after: DeleteSample): String? {
        val count = cursor - after.cursor
        if (count !in 1..left.length || right != after.right) return null
        val prefix = left.dropLast(count)
        if (!after.left.endsWith(prefix) || prefix.isEmpty() && after.cursor != 0) return null
        val removed = left.takeLast(count)
        if (removed.first().isLowSurrogate() || removed.last().isHighSurrogate()) return null
        return removed
    }
}

internal data class DeleteStamp(val cursor: Int, val left: Int, val right: Int)
internal class DeletedRun(val value: String, private val stamp: DeleteStamp, private val time: Long) {
    fun valid(sample: DeleteSample, now: Long) = now - time in 0..EXPIRE_MS && sample.stamp() == stamp

    companion object {
        fun finish(before: DeleteSample, after: DeleteSample, prior: DeletedRun?, started: Long,
                   now: Long): DeletedRun? {
            val removed = before.removedUntil(after) ?: return prior?.takeIf { it.valid(after, now) }
            val join = prior != null && prior.valid(before, started) && started - prior.time <= JOIN_MS &&
                removed.length + prior.value.length <= DELETE_LIMIT
            return DeletedRun(if (join) removed + prior!!.value else removed, after.stamp(), now)
        }
    }
}

internal fun undoAllowed(type: Int, options: Int): Boolean {
    if (options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 ||
        type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
    return when (type and InputType.TYPE_MASK_VARIATION) {
        InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
        InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> true
        else -> false
    }
}

internal data class UndoHintPlacement(val top: Float, val height: Float)

internal fun undoHintPlacement(
    key: DoubaoKeyFaces.Face, keys: DoubaoKeyFaces, boardHeight: Int, density: Float
): UndoHintPlacement? {
    val keyBottom = key.visualBottom
    val keyHeight = key.visualHeight
    if (keyHeight <= 0 || boardHeight <= 0 || density <= 0f) return null
    // Align to the actual row below Delete, including a floating keyboard's insets.
    val below = keys.at(key.cx, keyBottom + keyHeight * .55f)
    if (below != null && below.visualTop >= keyBottom && below.visualBottom <= boardHeight &&
        below.visualHeight.toFloat() in (keyHeight * .7f)..(keyHeight * 1.3f)) {
        return UndoHintPlacement(below.visualTop.toFloat(), below.visualHeight.toFloat())
    }
    val gap = minOf(5f * density, keyHeight * .15f)
    val available = boardHeight - keyBottom - gap
    // Follow the downward gesture. Shrink on a compact last row, and clamp to
    // the bottom edge when the host places Delete in the very last slot.
    val normal = minOf(keyHeight.toFloat(), 42f * density, boardHeight.toFloat())
    val height = available.coerceIn(normal * .7f, normal)
    return UndoHintPlacement(minOf(keyBottom + gap, boardHeight - height).coerceAtLeast(0f), height)
}

/** One downstroke. Let the IME keep taps, repeat, upward clear and its undo.
 * Once a downward gesture owns the pointer we must never forward its UP. */
internal class DeleteSwipe(
    val key: DoubaoKeyFaces.Face, private val x: Float, private val y: Float, slop: Float
) {
    private val start = maxOf(slop, key.visualHeight * .12f)
    private val confirm = maxOf(start * 1.6f, key.visualHeight * .42f)
    var owned = false
        private set
    var selected = false
        private set
    var native = false
        private set

    var cancelled = false
        private set

    fun cancel() {
        cancelled = true
        selected = false
    }

    fun move(px: Float, py: Float, armed: Boolean) {
        if (native || cancelled) return
        val dy = py - y
        val dx = kotlin.math.abs(px - x)
        if (!owned) {
            if (dy <= -start || (dx >= start * 2 && dx > dy)) {
                native = true
                return
            }
            if (!armed || dy < start || dy < dx) return
            owned = true
        }
        selected = dy >= confirm && dx <= maxOf(key.width.toFloat(), dy)
    }
}

/** Track real keyboard gestures on the UI thread. The native clear menu may
 * never run for a partial deletion. Keep only the most recent verified run in
 * memory in its own editor; never write it to preferences, logs or clipboard. */
internal object DoubaoDeleteUndo {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var editor: WeakReference<EditorInfo>? = null
    private var connection: WeakReference<InputConnection>? = null
    private var owner: WeakReference<View>? = null
    private var host: DoubaoActions? = null
    private var pending: DeletedRun? = null
    private var before: DeleteSample? = null
    private var started = 0L
    private var swipe: DeleteSwipe? = null
    private var settling = false
    private val expire = Runnable { clear() }
    private val settle = Runnable { runCatching { finish(canRetry = true) }.onFailure { clear() } }
    private val retry = Runnable { runCatching { finish() }.onFailure { clear() } }

    fun prompt(view: View): DeleteSwipe? =
        swipe?.takeIf { it.owned && !it.cancelled && owner?.get() === view }

    fun touch(
        view: View, event: MotionEvent, keys: DoubaoKeyFaces, actions: DoubaoActions,
        cancelHost: (MotionEvent) -> Unit
    ): Boolean {
        val what = event.actionMasked
        if (what == MotionEvent.ACTION_DOWN) {
            val key = keys.hit(event.x, event.y)
            if (key?.caption != KeyCaption.DELETE || !enabled()) clear()
            else runCatching { begin(view, key, actions, event) }.onFailure { clear() }
            return false
        }
        val gesture = swipe ?: return false
        if (view !== owner?.get()) return false
        if (what == MotionEvent.ACTION_CANCEL || event.pointerCount != 1) {
            if (!gesture.owned || what == MotionEvent.ACTION_CANCEL) clear()
            else {
                gesture.cancel()
                view.invalidate()
            }
            return gesture.owned
        }
        if (what != MotionEvent.ACTION_MOVE && what != MotionEvent.ACTION_UP) return gesture.owned
        val wasOwned = gesture.owned
        val wasSelected = gesture.selected
        val armed = pending != null && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
        gesture.move(event.x, event.y, armed)
        if (gesture.native) {
            // Do not turn a native clear into a second partial undo.
            clear()
            return false
        }
        if (!gesture.owned) {
            if (what == MotionEvent.ACTION_UP) {
                swipe = null
                settling = true
                main.postDelayed(settle, 70L)
            }
            return false
        }
        if (!wasOwned) {
            // Stop the host's repeat timer and release the real key exactly once.
            val cancel = MotionEvent.obtain(event)
            try {
                cancel.action = MotionEvent.ACTION_CANCEL
                cancelHost(cancel)
            } finally {
                cancel.recycle()
            }
            keys.cancel()
            before = null
            view.invalidate()
        }
        if (wasSelected != gesture.selected) {
            if (gesture.selected) actions.feedback(view, undo = true)
            view.invalidate()
        }
        if (what == MotionEvent.ACTION_UP) {
            if (gesture.selected) {
                runCatching { restore() }
                clear()
            } else {
                swipe = null
                view.invalidate()
            }
        }
        return true
    }

    private fun enabled() = WeTypeSettings.readProfilesXposed().undoDeletes

    private fun begin(view: View, key: DoubaoKeyFaces.Face, actions: DoubaoActions, event: MotionEvent) {
        val service = actions.service() ?: return clear()
        val info = service.currentInputEditorInfo ?: return clear()
        val input = service.currentInputConnection ?: return clear()
        if (editor?.get() !== info || connection?.get() !== input || owner?.get() !== view) clear()
        editor = WeakReference(info)
        connection = WeakReference(input)
        owner = WeakReference(view)
        host = actions
        val sample = sample() ?: return clear()
        // A fast second tap can arrive before the posted edit has been sampled.
        if (settling) finish(sample)
        started = SystemClock.uptimeMillis()
        pending = pending?.takeIf { it.valid(sample, started) }
        before = sample
        swipe = DeleteSwipe(key, event.x, event.y, ViewConfiguration.get(view.context).scaledTouchSlop.toFloat())
        main.removeCallbacks(expire)
        main.postDelayed(expire, EXPIRE_MS)
    }

    private fun sample(): DeleteSample? {
        val actions = host ?: return null
        val service = actions.service() ?: return null
        val input = connection?.get() ?: return null
        val info = editor?.get() ?: return null
        if (owner?.get()?.isShown != true || service.currentInputEditorInfo !== info ||
            service.currentInputConnection !== input || !enabled() || !undoAllowed(info.inputType, info.imeOptions) ||
            actions.secure() || actions.composing()) return null
        return readDeleteSample(input)
    }

    private fun finish(current: DeleteSample? = sample(), canRetry: Boolean = false) {
        main.removeCallbacks(settle)
        main.removeCallbacks(retry)
        val old = before ?: return
        if (canRetry && (current == null || current.stamp() == old.stamp())) {
            // Some editors finish their asynchronous delete after the first frame.
            main.postDelayed(retry, 135L)
            return
        }
        settling = false
        before = null
        pending = current?.let { DeletedRun.finish(old, it, pending, started, SystemClock.uptimeMillis()) }
        main.removeCallbacks(expire)
        main.postDelayed(expire, EXPIRE_MS)
    }

    private fun restore() {
        val run = pending ?: return
        val current = sample() ?: return
        if (run.valid(current, SystemClock.uptimeMillis())) connection?.get()?.commitText(run.value, 1)
    }

    fun clear() {
        if (owner != null) {
            main.removeCallbacks(settle)
            main.removeCallbacks(retry)
            main.removeCallbacks(expire)
            if (swipe?.owned == true) owner?.get()?.invalidate()
        }
        before = null
        pending = null
        swipe = null
        connection = null
        editor = null
        owner = null
        host = null
        settling = false
    }
}

internal fun readDeleteSample(input: InputConnection): DeleteSample? {
    val text = runCatching { input.getSurroundingText(DELETE_LIMIT, GUARD, 0) }.getOrNull()
    if (text == null) {
        // Custom editors sometimes implement only the pre-Android 12 calls.
        if (!input.getSelectedText(0).isNullOrEmpty()) return null
        val left = input.getTextBeforeCursor(DELETE_LIMIT + 1, 0) ?: return null
        if (left.length > DELETE_LIMIT) return null
        val right = input.getTextAfterCursor(GUARD, 0) ?: return null
        return DeleteSample(left.toString(), right.take(GUARD).toString(), left.length)
    }
    val cut = text.selectionStart
    if (cut != text.selectionEnd || cut !in 0..text.text.length) return null
    if (text.offset < 0 && cut >= DELETE_LIMIT) return null
    val left = text.text.subSequence(maxOf(0, cut - DELETE_LIMIT), cut).toString()
    val right = text.text.subSequence(cut, minOf(text.text.length, cut + GUARD)).toString()
    return DeleteSample(left, right, maxOf(0, text.offset) + cut)
}
