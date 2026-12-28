package io.github.diandd.douimehook.wetype.hook

/**
 * A docked Doubao IME can own a transparent, full-height mInputFrame. Only the
 * keyboard, not that outer frame, identifies the top edge of the material.
 * The lower edge always reaches the window bottom, including native risers.
 */
internal fun resolveDoubaoBackgroundUpdate(
    decor: WeTypeBackgroundLayout,
    board: WeTypeBackgroundLayout?,
    toolbar: WeTypeBackgroundLayout?,
    input: WeTypeBackgroundLayout?,
    visibleImeHeight: Int?
): WeTypeBackgroundUpdate {
    if (!decor.isShown) return WeTypeBackgroundUpdate.Hidden
    if (!decor.isLaidOut || decor.isLayoutRequested) return WeTypeBackgroundUpdate.PendingLayout
    if (decor.height <= 0 || (visibleImeHeight != null && visibleImeHeight <= 0)) {
        return WeTypeBackgroundUpdate.Hidden
    }
    // The board also includes content above the toolbar (e.g. common phrases).
    // Do not shorten it to just the keys. A toolbar is a useful second anchor
    // when an OEM stretches the board to match the entire decor.
    for (view in listOfNotNull(board, toolbar, input)) {
        if (!view.isShown) continue
        if (!view.isLaidOut || view.isLayoutRequested) return WeTypeBackgroundUpdate.PendingLayout
        val top = view.windowTop - decor.windowTop
        if (view.height <= 0 || top !in 0 until decor.height) continue
        if (top == 0 && view.height >= decor.height) continue
        return resolveWeTypeBackgroundUpdate(decor, listOf(view))
    }
    // A collapsed/hidden keyboard and the floating proxy may have full-screen
    // or empty insets. Neither is an instruction to blur the application.
    if (visibleImeHeight != null && visibleImeHeight in 1 until decor.height) {
        return WeTypeBackgroundUpdate.Ready(
            WeTypeBackgroundBounds(decor.height - visibleImeHeight, visibleImeHeight)
        )
    }
    return WeTypeBackgroundUpdate.Hidden
}

/**
 * Editor restarts and panel swaps may report a collapsed IME for one traversal.
 * Only an existing surface in the same docked window can bridge that gap.
 * A pending layout already schedules its own traversal, a collapse needs one check.
 */
internal class DoubaoBackgroundContinuity {
    var recheckCollapse = false
        private set

    fun resolve(
        measured: WeTypeBackgroundUpdate,
        canRestore: Boolean,
        inputViewShown: Boolean
    ): WeTypeBackgroundUpdate {
        recheckCollapse = measured == WeTypeBackgroundUpdate.Hidden &&
            canRestore && inputViewShown && !recheckCollapse
        return when {
            measured is WeTypeBackgroundUpdate.Ready -> measured
            !canRestore -> WeTypeBackgroundUpdate.Hidden
            recheckCollapse -> WeTypeBackgroundUpdate.PendingLayout
            else -> measured
        }
    }

    fun reset() {
        recheckCollapse = false
    }
}

/**
 * Height of the strip above a full-width overlay, in the underlying view's
 * coordinates. The toolbar editor leaves the live toolbar visible, and the
 * expanded candidate panel leaves the composition row above its tabs.
 * A partial popup must leave its underlying view intact.
 */
internal fun doubaoUncoveredHeaderHeight(
    width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int
): Int? {
    if (width <= 0 || height <= 0 || left > 0 || right < width || top >= height || bottom < height) return null
    return maxOf(top, 0)
}
