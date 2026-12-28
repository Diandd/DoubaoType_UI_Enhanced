package io.github.diandd.douimehook.wetype.hook

import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.ImageView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.floor
import kotlin.math.roundToInt

/** Aim slightly above the middle of the usable bar. A tall keyboard riser must
 * never increase the travel. Both sides stop at the tighter clipping edge. */
internal fun miuiButtonLift(
    barHeight: Int, navigationOverlap: Int, higherCenter: Float, headroom: Float
): Int {
    if (barHeight <= 0 || !higherCenter.isFinite() || !headroom.isFinite()) return 0
    val usable = barHeight - navigationOverlap.coerceIn(0, barHeight / 3)
    val desired = (higherCenter - usable * .40f).roundToInt()
    return minOf(desired, barHeight / 8, floor(headroom).toInt()).coerceAtLeast(0)
}

/** Scoped to the system bottom area registered for this IME window. The
 * keyboard, fullscreen spacer and MIUI bar keep their original dimensions. */
internal class DoubaoMiuiButtons(
    area: View,
    private val eligible: () -> Boolean
) : ViewTreeObserver.OnGlobalLayoutListener, View.OnAttachStateChangeListener {
    private val bar = WeakReference(area)
    private var observer: WeakReference<ViewTreeObserver>? = null
    private data class Move(val original: Float, val applied: Float)
    private val moves = WeakHashMap<View, Move>()
    private val position = IntArray(2)

    fun bind() {
        val area = bar.get() ?: return
        area.addOnAttachStateChangeListener(this)
        if (area.isAttachedToWindow) onViewAttachedToWindow(area)
    }

    override fun onViewAttachedToWindow(v: View) {
        val tree = v.viewTreeObserver
        if (observer?.get() !== tree) {
            stopObserving()
            tree.addOnGlobalLayoutListener(this)
            observer = WeakReference(tree)
        }
        if (v.isLaidOut) onGlobalLayout()
    }

    override fun onViewDetachedFromWindow(v: View) = stopObserving()

    private fun stopObserving() {
        observer?.get()?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
        observer = null
        restore()
    }

    fun release() {
        bar.get()?.removeOnAttachStateChangeListener(this)
        stopObserving()
    }

    private fun restore() {
        moves.forEach { (view, move) ->
            if (view.translationY == move.applied) view.translationY = move.original
        }
        moves.clear()
    }

    private fun original(view: View): Float {
        val current = view.translationY
        return moves[view]?.takeIf { it.applied == current }?.original ?: current
    }

    private fun move(view: View, lift: Int) {
        val before = original(view)
        val after = before - lift
        if (view.translationY != after) {
            moves[view] = Move(before, after)
            view.translationY = after
        }
    }

    override fun onGlobalLayout() {
        val area = bar.get() as? ViewGroup ?: return restore()
        if (!area.isShown || area.height <= 0 || !eligible()) return restore()
        update(area, navigationOverlap(area))
    }

    private fun navigationOverlap(area: View): Int {
        val inset = area.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
        if (inset <= 0) return 0
        area.getLocationInWindow(position)
        return (position[1] + area.height - (area.rootView.height - inset)).coerceIn(0, area.height)
    }

    // A separate component on some HyperOS versions owns the resource IDs.
    // Resolve entry names only inside mMiuiBottomArea, never in the app window.
    private fun button(area: View, name: String): View? {
        if (area.visibility != View.VISIBLE) return null
        if (area.id != View.NO_ID && area.id != 0 &&
            runCatching { area.resources.getResourceEntryName(area.id) }.getOrNull() == name) return area
        if (area is ViewGroup) for (i in 0 until area.childCount) {
            button(area.getChildAt(i), name)?.let { return it }
        }
        return null
    }

    private data class Target(val view: View, val center: Float, val room: Float)

    /** Take a tight single-button wrapper with its icon, so its clipping
     * boundary and touch listener stay together. Stop at any shared row. */
    private fun target(area: ViewGroup, icon: View): Target? {
        if (icon.height <= 0 || icon.width <= 0) return null
        val ink = RectF(0f, 0f, icon.width.toFloat(), icon.height.toFloat())
        if (icon is ImageView) {
            val bounds = icon.drawable?.bounds
            if (bounds != null && !bounds.isEmpty) {
                ink.set(bounds)
                icon.imageMatrix.mapRect(ink)
                ink.offset(icon.paddingLeft.toFloat(), icon.paddingTop.toFloat())
            }
        }
        var layer = icon
        var node = icon
        var room = Float.POSITIVE_INFINITY
        while (node !== area) {
            val parent = node.parent as? ViewGroup ?: return null
            if (node.scaleY != 1f || node.rotation != 0f || node.animation?.hasEnded() == false) return null
            ink.offset(0f, node.top + original(node) - parent.scrollY)
            if (parent !== area && parent.childCount == 1 && layer === node) {
                layer = parent
            } else {
                val edge = if (parent.clipToPadding) parent.paddingTop else 0
                room = minOf(room, ink.top - edge)
            }
            node = parent
        }
        return Target(layer, ink.centerY(), room)
    }

    private fun update(area: ViewGroup, overlap: Int) {
        val left = button(area, "input_bottom_button_left")?.let { target(area, it) }
        val right = button(area, "input_bottom_button_right")?.let { target(area, it) }
        if (left == null || right == null || left.view === right.view) return restore()
        // Some layouts put both buttons flush inside one tight horizontal row.
        // Lift the row only if it contains exactly that pair and the individual
        // views lack space. Never translate the bar or unrelated controls.
        val row = left.view.parent as? ViewGroup
        val pair = if (row != null && row !== area && row === right.view.parent && row.childCount == 2) {
            target(area, row)
        } else null
        val separateRoom = minOf(left.room, right.room)
        val lift = miuiButtonLift(area.height, overlap, minOf(left.center, right.center),
            maxOf(separateRoom, pair?.room ?: 0f))
        if (lift == 0) return restore()
        if (pair != null && lift > separateRoom) {
            if (moves.keys.any { it !== pair.view }) restore()
            move(pair.view, lift)
        } else {
            if (moves.keys.any { it !== left.view && it !== right.view }) restore()
            move(left.view, lift)
            move(right.view, lift)
        }
    }
}
