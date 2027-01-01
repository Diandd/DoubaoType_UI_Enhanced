package io.github.diandd.douimehook.wetype.hook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.diandd.douimehook.wetype.graphics.WeTypeKeyCornerCanvas
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.wetype.settings.WideNineMode
import io.github.diandd.douimehook.xposed.hookAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object DoubaoWideNine {
    enum class Target { FULL, LEFT, RIGHT }
    private var gridStyle: (() -> String?)? = null
    private var candidate: Field? = null
    private val watched = WeakHashMap<View, WeakReference<View>>()
    private val onLayout = View.OnLayoutChangeListener { v, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (l != oldL || t != oldT || r != oldR || b != oldB) watched[v]?.get()?.invalidate()
    }

    private fun wide(view: View): Boolean {
        val config = view.resources.configuration
        if (config.screenWidthDp < 600) return false
        val width = view.width.takeIf { it > 0 } ?: return true
        return width * 160 >= 600 * config.densityDpi
    }

    fun target(view: View, mode: WideNineMode): Target? {
        if (mode == WideNineMode.DEFAULT || DoubaoViews.inFloatingKeyboard(view)) return null
        val style = runCatching { gridStyle?.invoke() }.getOrNull()
        if (mode == WideNineMode.SINGLE) return Target.FULL.takeIf { style == "LANDSCAPE" }
        if (style != "PORTRAIT" || !wide(view)) return null
        val field = candidate ?: return null
        var root = view.parent
        while (root is ViewGroup && !field.declaringClass.isInstance(root)) root = root.parent
        if (root is View && DoubaoSplitSize.current(root) != null) return null
        val panel = runCatching { field.get(root) as? View }.getOrNull() ?: return null
        if (!watched.containsKey(panel)) panel.addOnLayoutChangeListener(onLayout)
        if (watched[panel]?.get() !== view) watched[panel] = WeakReference(view)
        if (panel.visibility != View.VISIBLE) return null
        val params = panel.layoutParams as? ViewGroup.MarginLayoutParams ?: return null
        return if (params.leftMargin < view.width / 2) Target.RIGHT else Target.LEFT
    }

    // The host owns pane switching, candidate snapshots and visibility checks.
    // Identify the layout predicate together with its board and style accessors.
    fun install(type: Class<*>?) {
        type ?: return
        for ((style, board, split) in listOf(Triple("I", "J", "j0"), Triple("F", "G", "f0"))) {
            val styleMethod = type.declaredMethods.firstOrNull {
                it.name == style && it.parameterCount == 0 && Modifier.isStatic(it.modifiers) &&
                    it.returnType.name == "com.bytedance.common_biz.ui.candidate.CandidateWindowStyle"
            }?.apply { isAccessible = true } ?: continue
            val current = type.declaredMethods.firstOrNull {
                it.name == board && it.parameterCount == 0 && Modifier.isStatic(it.modifiers) &&
                    it.returnType == String::class.java
            }?.apply { isAccessible = true } ?: continue
            val method = type.declaredMethods.firstOrNull {
                it.name == split && it.returnType == java.lang.Boolean.TYPE && it.parameterCount == 0 &&
                    !Modifier.isStatic(it.modifiers)
            } ?: continue
            candidate = type.declaredFields.firstOrNull {
                it.type.name == "com.bytedance.common_biz.more_candidate.Pinyin9SplitCandidateView"
            }?.apply { isAccessible = true }
            val styleOfGrid = {
                if (current.invoke(null) in boards) (styleMethod.invoke(null) as? Enum<*>)?.name else null
            }
            val panelField = candidate
            val syllables = panelField?.type?.declaredFields?.singleOrNull {
                it.type.name == "androidx.recyclerview.widget.RecyclerView" && !Modifier.isStatic(it.modifiers)
            }?.apply { isAccessible = true }
            // Let the host reflow its own items. Android then maps scrolling
            // and candidate selection to the scaled panel automatically.
            val layout = type.declaredMethods.firstOrNull {
                it.name == (if (style == "I") "G" else "D") &&
                    it.parameterTypes.contentEquals(arrayOf(Int::class.javaObjectType)) &&
                    it.returnType == android.widget.RelativeLayout.LayoutParams::class.java
            }
            if (panelField != null && layout != null) DoubaoSplitSize.install(type) { root ->
                if (WeTypeSettings.readProfilesXposed().wideNine == WideNineMode.SPLIT &&
                    !DoubaoViews.isFloating(root) && styleOfGrid() == "PORTRAIT")
                    panelField.get(root) as? View else null
            }
            if (panelField != null) layout?.hookAfter { p ->
                val root = p.thisObject as? View ?: return@hookAfter
                val panel = panelField.get(root) as? View ?: return@hookAfter
                val params = p.result as? ViewGroup.MarginLayoutParams ?: return@hookAfter
                if (WeTypeSettings.readProfilesXposed().wideNine != WideNineMode.SPLIT ||
                    !wide(root) || styleOfGrid() != "PORTRAIT" || DoubaoViews.isFloating(root)) {
                    if (resized.remove(panel) != null) {
                        syllableColumn(syllables, panel, collapse = false)
                        panel.scaleX = 1f
                        panel.scaleY = 1f
                        panel.resetPivot()
                    }
                    return@hookAfter
                }
                val width = (p[0] as? Int)?.takeIf { it > 0 } ?: root.width
                if (width <= 0 || params.height <= 0 || params.width <= 0) return@hookAfter
                val compact = DoubaoSplitSize.current(root)
                val scale = compact?.barScale ?: (params.width.toFloat() / params.height).coerceIn(.65f, 1f)
                val gap = (width * MARGIN).roundToInt()
                params.leftMargin = (if (params.leftMargin < width / 2) 0 else width / 2) + gap
                val height = params.height
                params.width = ((width / 2 - 2 * gap) / scale).roundToInt()
                if (compact != null) params.topMargin = compact.top
                params.height = (params.height * .97f * (compact?.keyScale ?: 1f) / scale).roundToInt()
                // RelativeLayout limits its children to the space from the
                // leading margins to the far edges, before applying scale.
                params.rightMargin = minOf(0, width - params.leftMargin - params.width)
                params.bottomMargin = minOf(0, height - params.height)
                if (resized.put(panel, scale) != scale) {
                    syllableColumn(syllables, panel, collapse = true)
                    panel.pivotX = 0f
                    panel.pivotY = 0f
                    panel.scaleX = scale
                    panel.scaleY = scale
                }
            }
            method.hookAfter { p ->
                val mode = WeTypeSettings.readProfilesXposed().wideNine
                if (mode == WideNineMode.DEFAULT) return@hookAfter
                val root = p.thisObject as? View ?: return@hookAfter
                if (DoubaoViews.isFloating(root)) return@hookAfter
                when (styleOfGrid()) {
                    "LANDSCAPE" -> if (mode == WideNineMode.SINGLE) p.result = false
                    "PORTRAIT" -> if (mode == WideNineMode.SPLIT && candidate != null && wide(root) &&
                        DoubaoKeyboard.canSplitCandidates()) p.result = true
                }
            }
            gridStyle = styleOfGrid
            return
        }
    }

    // Portrait T9 already has a syllable selector on the key rail. Collapse
    // only the duplicate column, leaving the host's selection state and
    // snapshot refreshes alone. Restore its weight on return to landscape.
    private val resized = WeakHashMap<View, Float>()
    private val weights = WeakHashMap<View, Float>()
    private fun syllableColumn(field: Field?, panel: View, collapse: Boolean) {
        val list = field?.get(panel) as? View ?: return
        val parent = list.parent as? LinearLayout ?: return
        val params = list.layoutParams as? LinearLayout.LayoutParams ?: return
        if (parent.orientation != LinearLayout.HORIZONTAL || parent.getChildAt(0) !== list || params.width != 0) return
        if (collapse) {
            if (params.weight <= 0f) return
            weights[list] = params.weight
            params.weight = 0f
        } else params.weight = weights.remove(list) ?: return
        list.layoutParams = params
    }

    const val MARGIN = .03f
    private val boards = setOf("key_9", "key_stroke", "key_number", "key_number_from26")
}

// The host lays out its native key bitmap independently of the candidate
// view. Remap only when the measured keypad and requested layout differ.
internal class NinePane private constructor(
    private val start: Int, private val end: Int, private val inset: Int, private val scale: Float, val top: Int
) {
    val narrow get() = scale < 1f
    fun x(value: Float) = (value - start) * scale + inset
    fun nativeX(value: Float) = (value - inset) / scale + start
    private val inverse by lazy(LazyThreadSafetyMode.NONE) {
        Matrix().apply {
            setScale(1f / scale, 1f)
            postTranslate(nativeX(0f), 0f)
        }
    }
    private val src by lazy(LazyThreadSafetyMode.NONE) { Rect() }
    private val dst by lazy(LazyThreadSafetyMode.NONE) { Rect() }
    private val paint by lazy(LazyThreadSafetyMode.NONE) { Paint(Paint.FILTER_BITMAP_FLAG) }
    private var anchor = 0f
    private var onBoard = false
    private var underlay: Bitmap? = null
    private val menuInverse by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private var menuScale = 1f
    private var offset = 0f
    val menuVisible get() = underlay != null

    fun touch(event: MotionEvent): MotionEvent? {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onBoard = event.y >= top
            anchor = nativeX(event.x)
        }
        if (!onBoard) return null
        return MotionEvent.obtain(event).apply { transform(if (menuVisible) menuInverse else inverse) }
    }

    // The host draws its long-press menu into the same bitmap as the keys.
    // Save the keypad under it once and translate the menu intact, including
    // its original hit regions. No editor or candidate area is copied.
    fun beforeMenu(bitmap: Bitmap, bounds: RectF) {
        if (underlay != null || top !in 0 until bitmap.height || end > bitmap.width) return
        underlay = Bitmap.createBitmap(bitmap, start, top, end - start, bitmap.height - top)
        val left = if (narrow) inset.toFloat() else 0f
        val span = if (narrow) scale * (end - start) else bitmap.width.toFloat()
        menuScale = minOf(1f, span / bounds.width())
        val xMin = left - bounds.left * menuScale
        offset = (x(anchor) - anchor * menuScale).coerceIn(xMin, xMin + (span - bounds.width() * menuScale).coerceAtLeast(0f))
        menuInverse.setScale(1f / menuScale, 1f / menuScale)
        menuInverse.postTranslate(-offset / menuScale, bounds.bottom * (1f - 1f / menuScale))
    }

    fun endMenu() { underlay = null }

    fun drawMenu(canvas: Canvas, bitmap: Bitmap, bounds: RectF, radius: Float, surface: WeTypeKeyCornerCanvas) {
        if (!menuVisible || bounds.isEmpty) return
        val save = canvas.save()
        try {
            canvas.translate(bounds.left * menuScale + offset, bounds.bottom - bounds.height() * menuScale)
            canvas.scale(menuScale, menuScale)
            surface.clipAtOrigin(canvas, bounds.width(), bounds.height(), radius)
            canvas.drawBitmap(bitmap, -bounds.left, -bounds.top, null)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    // Keep the native label, side contours and icons at their original size.
    // The two empty strips between a contour and its label absorb the width.
    fun draw(canvas: Canvas, bitmap: Bitmap, left: Int, y: Int, right: Int, bottom: Int,
             surface: WeTypeKeyCornerCanvas, radius: Float, rail: Boolean = false) {
        val l = x(left.toFloat()).roundToInt()
        val r = x(right.toFloat()).roundToInt()
        val width = right - left
        if (narrow) {
            val h = bottom - y
            val w = r - l
            if (h <= 0 || w <= 0) return
            val base = underlay
            val save = canvas.save()
            try {
                canvas.translate(l.toFloat(), y.toFloat())
                surface.clipAtOrigin(canvas, w.toFloat(), h.toFloat(), minOf(radius, w / 2f, h / 2f))
                // A vertical rail has its own scrolling separators. For keys,
                // reduce the central artwork uniformly and extend the empty
                // space above and below it to keep the original row pitch.
                val sw = if (rail) w else minOf(width, maxOf(w, (width * .79f).roundToInt()))
                val sx = left + (width - sw) / 2
                fun band(a: Int, b: Int, c: Int, d: Int) {
                    src.set(sx, y + a, sx + sw, y + b)
                    if (base != null) src.offset(-start, -top)
                    dst.set(0, c, w, d)
                    canvas.drawBitmap(base ?: bitmap, src, dst, paint)
                }
                if (rail) band(0, h, 0, h) else {
                    val edge = (h * .17f).roundToInt()
                    val pad = ((h - (h - 2 * edge) * w.toFloat() / sw) * .5f).roundToInt()
                    band(edge, edge + 1, 0, pad)
                    band(edge, h - edge, pad, h - pad)
                    band(h - edge - 1, h - edge, h - pad, h)
                }
            } finally {
                canvas.restoreToCount(save)
            }
            return
        }
        val pad = (r - l - width) / 2
        val side = (width * if (bottom - y > width) .34f else .23f).roundToInt()
        if (side <= 0 || pad <= 0) return
        val base = underlay
        fun strip(a: Int, b: Int, c: Int, d: Int) {
            src.set(a, y, b, bottom)
            if (base != null) src.offset(-start, -top)
            dst.set(c, y, d, bottom)
            canvas.drawBitmap(base ?: bitmap, src, dst, null)
        }
        strip(left, left + side, l, l + side)
        strip(left + side, left + side + 1, l + side, l + pad + side)
        strip(left + side, right - side, l + pad + side, l + pad + width - side)
        strip(right - side - 1, right - side, l + pad + width - side, r - side)
        strip(right - side, right, r - side, r)
    }

    companion object {
        fun fit(width: Int, railLeft: Int, railRight: Int, railTop: Int,
                keys: List<DoubaoKeyFaces.Face>, previous: NinePane? = null,
                target: DoubaoWideNine.Target = DoubaoWideNine.Target.FULL): NinePane? {
            if (width <= 0 || railRight <= railLeft || keys.size < 9) return null
            var left = railLeft
            var right = railRight
            var top = railTop
            for (key in keys) {
                if (!key.visible) continue
                left = minOf(left, key.left)
                right = maxOf(right, key.right)
                top = minOf(top, key.top)
            }
            val margin = minOf(left, width - right)
            if (margin < 0 || margin > width * .17f || top < 0) return null
            val span = (right - left).toFloat()
            val inset: Int
            val scale: Float
            if (target == DoubaoWideNine.Target.FULL) {
                if (span !in width * .32f..width * .56f) return null
                inset = margin
                scale = (width - 2f * margin) / span
            } else {
                if (span < width * .73f) return null
                val gap = (width * DoubaoWideNine.MARGIN).roundToInt()
                inset = if (target == DoubaoWideNine.Target.RIGHT) width / 2 + gap else gap
                scale = (width / 2 - 2f * gap) / span
            }
            if (previous != null && previous.start == left && previous.end == right &&
                previous.top == top && previous.inset == inset && previous.scale == scale) return previous
            return NinePane(left, right, inset, scale, top)
        }
    }
}
