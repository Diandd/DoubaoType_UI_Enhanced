package io.github.diandd.douimehook.wetype.hook

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import io.github.diandd.douimehook.xposed.HookEnvironment
import io.github.diandd.douimehook.xposed.sameAs
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Dimensions exclude the host's bottom padding and the system navigation bar. */
internal data class SplitSize(
    val width: Int, val nativeHeight: Int, val header: Int,
    val keyScale: Float, val barScale: Float
) {
    val top = (header * barScale).roundToInt()
    val height = top + ((nativeHeight - header) * keyScale).roundToInt()
    val barWidth = (width / barScale).roundToInt()
    private val inset = (width * (.5f - keyScale) / 2f).roundToInt()
    fun keyboardX(panelOnLeft: Boolean) = inset + if (panelOnLeft) width / 2 else 0

    companion object {
        fun fit(width: Int, body: Int, header: Int, density: Float): SplitSize? {
            if (width <= 0 || density <= 0 || width < 600 * density || header !in 1 until body) return null
            val keys = body - header
            // Some tablets already provide a short board. Keep its row height
            // and use the horizontal-only layout for that case.
            if (keys < width * .46f) return null
            // Leave a gutter on both sides. A denser display can use a
            // little more of each half to keep four usable rows.
            val keyScale = (164f * density / keys).coerceIn(.46f, .48f)
            val barScale = (width * .086f / header).coerceIn(.5f, 1f)
            return SplitSize(width, body, header, keyScale, barScale)
        }
    }
}

internal object DoubaoSplitSize {
    private class Parts(val board: View, val key: View, val bar: View, val panel: View)
    private class Active(parts: Parts, var spec: SplitSize) {
        val key = WeakReference(parts.key)
        val bar = WeakReference(parts.bar)
        private val barZ = parts.bar.translationZ
        fun clear() {
            bar.get()?.translationZ = barZ
            for (view in listOfNotNull(key.get(), bar.get())) {
                view.scaleX = 1f
                view.scaleY = 1f
                view.translationX = 0f
                view.translationY = 0f
                view.resetPivot()
            }
        }
    }
    private val active = WeakHashMap<View, Active>()
    fun current(root: View): SplitSize? = active[root]?.spec

    private fun find(root: ViewGroup, panel: View?): Parts? {
        if (panel == null || panel.visibility != View.VISIBLE ||
            panel.layoutParams !is ViewGroup.MarginLayoutParams) return null
        val area = panel.parent as? ViewGroup ?: return null
        val board = area.parent as? ViewGroup ?: return null
        if (board !== DoubaoViews.find(root, "keyboard_whole_board_area") ||
            area !== DoubaoViews.find(root, "keyboard_main_container_area")) return null
        val toolbar = DoubaoViews.find(area, "native_candidate_bar") ?: return null
        if (toolbar.parent !== area || board.layoutParams.height != area.layoutParams.height) return null
        for (i in 0 until area.childCount) {
            val child = area.getChildAt(i)
            if (child.isVisible && child.javaClass.name == DoubaoKeyboard.VIEW)
                return Parts(board, child, toolbar, panel)
        }
        return null
    }

    fun install(rootClass: Class<*>, candidate: (ViewGroup) -> View?) {
        val measure = rootClass.declaredMethods.firstOrNull {
            it.name == "onMeasure" && it.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE)
        } ?: return
        HookEnvironment.registerHook(measure, "splitHeight") { chain ->
            val root = chain.thisObject as? ViewGroup ?: return@registerHook chain.proceed()
            val parts = find(root, candidate(root))
            val width = View.MeasureSpec.getSize(chain.args[0] as Int)
            val spec = parts?.let {
                SplitSize.fit(width, it.board.layoutParams.height, it.bar.layoutParams.height,
                    root.resources.displayMetrics.density)
            }
            val bar = parts?.bar?.layoutParams as? ViewGroup.MarginLayoutParams
            if (parts == null || spec == null || bar == null) {
                active.remove(root)?.clear()
                return@registerHook chain.proceed()
            }
            val previous = active[root]
            if (previous?.key?.get() === parts.key && previous.bar.get() === parts.bar) {
                previous.spec = spec
            } else {
                previous?.clear()
                active[root] = Active(parts, spec)
            }
            // Measure a real, shorter IME. The inner keyboard keeps its native
            // coordinates and Android maps all touch pointers through the
            // same transform as rendering. Keep the toolbar full-width.
            val board = parts.board.layoutParams
            val oldWidth = bar.width
            val oldMargin = bar.rightMargin
            try {
                board.height = spec.height
                bar.width = spec.barWidth
                bar.rightMargin = width - spec.barWidth
                val result = chain.proceed()
                val pane = parts.panel.layoutParams as ViewGroup.MarginLayoutParams
                place(parts.key, spec.keyScale, spec.keyboardX(pane.leftMargin < width / 2).toFloat(),
                    spec.top - spec.header * spec.keyScale)
                place(parts.bar, spec.barScale, 0f, 0f)
                // The host forwards taps on the transparent keyboard header
                // in key coordinates. Keep the bar above it so Android maps
                // the whole gesture directly through the toolbar's own scale.
                if (parts.bar.z <= parts.key.z) parts.bar.z = parts.key.z + 1f
                result
            } finally {
                if (board.height == spec.height) board.height = spec.nativeHeight
                if (bar.width == spec.barWidth) bar.width = oldWidth
                if (bar.rightMargin == width - spec.barWidth) bar.rightMargin = oldMargin
            }
        }
    }

    private fun place(view: View, scale: Float, x: Float, y: Float) {
        // On the first measure an implicit centre pivot can also read as
        // zero. Pin it explicitly before Android assigns the initial bounds.
        if (!view.isPivotSet || view.pivotX != 0f) view.pivotX = 0f
        if (view.pivotY != 0f) view.pivotY = 0f
        if (view.scaleX != scale) view.scaleX = scale
        if (view.scaleY != scale) view.scaleY = scale
        if (view.translationX != x) view.translationX = x
        if (view.translationY != y) view.translationY = y
    }
}
