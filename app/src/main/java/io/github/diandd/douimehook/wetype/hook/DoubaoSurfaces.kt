package io.github.diandd.douimehook.wetype.hook

import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import io.github.diandd.douimehook.wetype.graphics.SwipeHintBackground
import io.github.diandd.douimehook.wetype.settings.DARK_KEY_COLOR_GROUP_ID
import io.github.diandd.douimehook.wetype.settings.LIGHT_KEY_COLOR_GROUP_ID
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import java.util.WeakHashMap

/** Cards sit on the IME material. A floating menu can have text or keys behind it. */
internal class DoubaoSurfaceStyle(view: View) {
    private val snapshot = WeTypeSettings.readSnapshotXposed(view.resources)
    private val dark = WeTypeSettings.isHostDarkMode(view.resources)
    private val density = view.resources.displayMetrics.density
    val key = snapshot.appearanceColors.getValue(if (dark) DARK_KEY_COLOR_GROUP_ID else LIGHT_KEY_COLOR_GROUP_ID)
    val bubble = doubaoBubbleColor(key, snapshot.backgroundColor, dark)
    val keyCorner = snapshot.keyCornerRadius
    val radius = WeTypeSettings.keyCornerRadiusToHostUnits(keyCorner) * density * .6f
    val windowRadius = snapshot.cornerRadius * density

    fun apply(card: GradientDrawable, color: Int = key, corner: Float = radius) {
        if (card.color?.defaultColor != color) card.setColor(color)
        if (card.cornerRadius != corner) card.cornerRadius = corner
    }
}

/**
 * Only edit named IME surfaces. Clone the drawable before changing it so that
 * host selectors, insets and other instances sharing ConstantState survive.
 */
internal class DoubaoSurfaces {
    private class Entry(
        val original: Drawable,
        val replacement: Drawable,
        val card: GradientDrawable?,
        var visited: Boolean = true
    )
    private val entries = WeakHashMap<View, Entry>()
    val isEmpty get() = entries.isEmpty()

    fun begin() { entries.values.forEach { it.visited = false } }

    fun swipeHint(view: View, style: DoubaoSurfaceStyle, boardWidth: Int): Boolean {
        val bg = view.background ?: return false
        val old = entries[view]
        if (old != null && bg === old.replacement && bg is SwipeHintBackground) {
            old.visited = true
            bg.update(boardWidth, style.keyCorner, style.bubble)
            return true
        }
        // Doubao switches between two selectors on show. Read their original
        // selected colors without modifying a shared host drawable.
        if (bg !is StateListDrawable || view.backgroundTintList != null) return false
        val selected = (0 until bg.stateCount).firstOrNull {
            android.R.attr.state_selected in bg.getStateSet(it)
        } ?: return false
        val accent = (bg.getStateDrawable(selected) as? GradientDrawable)?.color?.defaultColor ?: return false
        val replacement = SwipeHintBackground(accent)
        replacement.update(boardWidth, style.keyCorner, style.bubble)
        entries[view] = Entry(bg, replacement, null)
        view.background = replacement
        return true
    }

    fun apply(view: View?, style: DoubaoSurfaceStyle, floating: Boolean = false,
              plain: Boolean = false) {
        if (view == null || view.backgroundTintList != null) return
        val bg = view.background ?: return
        val color = if (floating) style.bubble else style.key
        val old = entries[view]
        if (bg === old?.replacement) {
            old.visited = true
            old.card?.let { style.apply(it, color) }
            return
        }
        if (bg.isStateful || view.isSelected) return
        val copy: Drawable
        val shape: GradientDrawable
        when {
            plain || bg is ColorDrawable -> {
                shape = GradientDrawable()
                copy = shape
            }
            else -> {
                copy = bg.constantState?.newDrawable(view.resources)?.mutate() ?: return
                shape = when (copy) {
                    is GradientDrawable -> copy
                    is LayerDrawable -> if (copy.numberOfLayers == 1) copy.getDrawable(0) as? GradientDrawable else null
                    else -> null
                } ?: return
                if (shape.isStateful || shape.shape != GradientDrawable.RECTANGLE) return
            }
        }
        style.apply(shape, color)
        if (bg !is ColorDrawable && !plain) copy.alpha = bg.alpha
        entries[view] = Entry(bg, copy, shape)
        view.background = copy
    }

    fun hideImage(view: View) {
        val bg = view.background ?: return
        val old = entries[view]
        if (bg === old?.replacement) {
            old.visited = true
            return
        }
        val blank = ColorDrawable(0)
        entries[view] = Entry(bg, blank, null)
        view.background = blank
    }

    fun finish(all: Boolean = false) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val (view, entry) = iterator.next()
            if (!all && entry.visited) continue
            if (view.background === entry.replacement) view.background = entry.original
            iterator.remove()
        }
    }
}
