package io.github.diandd.douimehook.wetype.hook

import io.github.diandd.douimehook.wetype.settings.SwipeHint
import kotlin.math.abs

/** The slide belongs to the original cap, including when a finger crosses another row. */
internal class LetterSwipe(val x: Float, val y: Float, val height: Float, slop: Float) {
    private val start = maxOf(slop, height * .12f)
    private val confirm = maxOf(start * 1.6f, height * .42f)
    var owned = false
        private set
    var native = false
        private set
    var selected = false
        private set
    var cancelled = false
        private set
    val visible get() = owned && !cancelled && showing
    private var showing = false

    fun cancel() {
        cancelled = true
        selected = false
    }

    fun move(px: Float, py: Float, early: Boolean) {
        if (cancelled || native) return
        val dy = py - y
        val dx = abs(px - x)
        if (!owned) {
            if (!early || dy <= -start || dx >= start && dx * 1.15f > dy) {
                native = true
                return
            }
            if (dy < start) return
            owned = true
        }
        showing = dy >= start * .75f && dx <= maxOf(height * .7f, dy)
        selected = showing && dy >= confirm
    }
}

// Wide grid cells have the same vertical space as a regular letter key.
internal fun swipeHintWidth(width: Float, height: Float, grid: Boolean) =
    if (grid) minOf(width, height * .72f) else width

/** Computed from the actual free band below the baseline, never resize the main legend. */
internal fun effectiveSwipeHint(requested: SwipeHint, room: Float, width: Float): SwipeHint {
    if (requested == SwipeHint.HIDDEN || width <= 0 || room < width * .13f) return SwipeHint.HIDDEN
    if (requested == SwipeHint.LINE || room < width * .295f) return SwipeHint.LINE
    return when (requested) {
        SwipeHint.AUTO -> if (room >= width * .405f) SwipeHint.ICON else SwipeHint.LINE
        else -> requested
    }
}

// Doubao's single swipe preview is about 15% of the 26-key board width.
// Two- and three-item press menus start at about 22%.
internal fun swipeSymbolSide(width: Float, height: Float, boardWidth: Float): Float {
    if (width <= 0 || height <= 0 || boardWidth <= 0 || width > boardWidth * .19f ||
        width > height * 1.55f) return 0f
    return minOf(width, height * .88f, boardWidth * .116f)
}

internal fun shortcutTop(bottom: Float, height: Float, limit: Float): Float =
    minOf(bottom + height * .10f, limit - height).coerceAtLeast(bottom)
