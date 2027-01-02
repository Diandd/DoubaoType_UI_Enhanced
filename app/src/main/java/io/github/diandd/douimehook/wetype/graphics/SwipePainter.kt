package io.github.diandd.douimehook.wetype.graphics

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import androidx.core.graphics.PathParser
import io.github.diandd.douimehook.wetype.hook.effectiveSwipeHint
import io.github.diandd.douimehook.wetype.hook.shortcutTop
import io.github.diandd.douimehook.wetype.settings.SwipeAction
import io.github.diandd.douimehook.wetype.settings.SwipeBinding
import io.github.diandd.douimehook.wetype.settings.SwipeHint

/** Same paths and measurements in the editor and the keyboard. No host resources required. */
internal class SwipePainter(face: Typeface? = null) {
    private val brush = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ink = Rect()
    private val surface = WeTypeKeyCornerCanvas()
    private data class Caption(val size: Float, val width: Float, val label: String)
    private val captions = LruCache<String, Caption>(32)

    fun useFont(face: Typeface?) {
        if (brush.typeface == face) return
        brush.typeface = face
        captions.evictAll()
    }

    // Keyboard redraws are frequent. Keep truncation local to this painter and
    // recompute when moving between a key and a bubble or resizing the keyboard.
    private fun fit(text: String, width: Float): String {
        val old = captions.get(text)
        if (old != null && old.size == brush.textSize && old.width == width) return old.label
        val label = TextUtils.ellipsize(text, brush, width, TextUtils.TruncateAt.END).toString()
        captions.put(text, Caption(brush.textSize, width, label))
        return label
    }

    fun mark(
        canvas: Canvas, binding: SwipeBinding, mode: SwipeHint, chinese: Boolean,
        cx: Float, bottom: Float, width: Float, room: Float, color: Int, lineAccent: Int? = null
    ) {
        brush.color = color
        brush.style = Paint.Style.FILL
        val cy = bottom - room * .49f
        when (binding.hintMode(effectiveSwipeHint(mode, room, width))) {
            SwipeHint.LINE -> {
                if (lineAccent != null) brush.color = lineAccent
                val d = width * .025f
                canvas.drawRoundRect(cx - width * .14f, cy - d, cx + width * .14f, cy + d, d, d, brush)
            }
            SwipeHint.ICON -> icon(canvas, binding.action, cx, cy, minOf(width * .265f, room * .61f))
            SwipeHint.TEXT -> {
                val text = binding.hint(chinese)
                brush.textSize = minOf(width * .235f, room * .60f)
                if (binding.action == SwipeAction.TEXT) {
                    centered(canvas, fit(text, width * .80f), cx, cy)
                } else {
                    val measured = brush.measureText(text)
                    if (measured > width * .69f) brush.textSize *= width * .69f / measured
                    centered(canvas, text, cx, cy)
                }
            }
            else -> Unit
        }
    }

    fun prompt(
        canvas: Canvas, binding: SwipeBinding, chinese: Boolean, cx: Float, keyBottom: Float,
        keyHeight: Float, boardWidth: Float, boardHeight: Float, radius: Float,
        background: Int, accent: Int, foreground: Int, selected: Boolean
    ) {
        val h = minOf(keyHeight * .89f, boardWidth * .103f, boardHeight)
        if (h < 1f || boardWidth <= 0f) return
        // Only the bottom row (zero and decimal) lacks space underneath.
        val top = if (boardHeight - keyBottom < h) (keyBottom - keyHeight - h * 1.1f).coerceAtLeast(0f)
            else shortcutTop(keyBottom, h, boardHeight)
        brush.style = Paint.Style.FILL
        brush.textSize = h * if (chinese) .38f else .34f
        val padding = 1.29f * h // icon, gap and both ends of the bubble
        val text = fit(binding.prompt(chinese), minOf(boardWidth - padding, 3.5f * h))
        val w = minOf(boardWidth, brush.measureText(text) + padding)
        val x = cx.coerceIn(w * .5f, boardWidth - w * .5f)
        val left = x - w / 2
        drawSwipePlate(canvas, surface, brush, left, top, left + w, top + h,
            minOf(h * .5f, radius), background, accent, selected)
        brush.color = foreground
        icon(canvas, binding.action, left + h * .51f, top + h / 2, h * .43f)
        brush.style = Paint.Style.FILL
        centered(canvas, text, x + h * .27f, top + h / 2)
    }

    private fun centered(canvas: Canvas, text: String, x: Float, y: Float) {
        brush.getTextBounds(text, 0, text.length, ink)
        canvas.drawText(text, x - ink.exactCenterX(), y - ink.exactCenterY(), brush)
    }

    private fun icon(canvas: Canvas, action: SwipeAction, x: Float, y: Float, size: Float) {
        val save = canvas.save()
        canvas.translate(x - size / 2, y - size / 2)
        canvas.scale(size / 24, size / 24)
        brush.style = Paint.Style.STROKE
        brush.strokeWidth = 2.15f
        canvas.drawPath(iconPath(action), brush)
        canvas.restoreToCount(save)
    }

    companion object {
        fun iconPath(action: SwipeAction?) = if (action == null) unassigned else paths.getValue(action)

        private val unassigned by lazy {
            PathParser.createPathFromPathData("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M6 6L18 18")
        }
        private const val FRAME = "M2 6V2H6M18 2H22V6M2 18V22H6M18 22H22V18"
        private val paths by lazy {
            mapOf(
                SwipeAction.SELECT_ALL to "M3 8V3H8M16 3H21V8M3 16V21H8M16 21H21V16M8 16L12 7L16 16M10 13H14",
                SwipeAction.CUT_ALL to FRAME + "M10 8A2 2 0 1 1 6 8A2 2 0 1 1 10 8M10 16A2 2 0 1 1 6 16A2 2 0 1 1 10 16M9.5 14.5L18 6M9.5 9.5L18 18",
                SwipeAction.COPY_ALL to FRAME + "M10 10H18V18H10ZM6 14V6H14",
                SwipeAction.CUT to "M9 7A3 3 0 1 1 3 7A3 3 0 1 1 9 7M9 17A3 3 0 1 1 3 17A3 3 0 1 1 9 17M8.5 15L21 4M8.5 9L21 20",
                SwipeAction.COPY to "M10 8H19Q21 8 21 10V19Q21 21 19 21H10Q8 21 8 19V10Q8 8 10 8ZM4 16Q3 16 3 14V5Q3 3 5 3H14Q16 3 16 5",
                SwipeAction.PASTE to "M8 5H4V21H20V5H16M8 3H16V7H8ZM12 10V17M9 14L12 17L15 14",
                SwipeAction.UNDO to "M4 11H13Q20 11 20 18M9 5L3 11L9 17",
                SwipeAction.REDO to "M20 11H11Q4 11 4 18M15 5L21 11L15 17",
                SwipeAction.CLIPBOARD to "M8 5H4V21H20V5H16M8 3H16V7H8ZM8 12H16M8 16H14",
                SwipeAction.EMOJI to "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M8.5 10V10.3M15.5 10V10.3M8 14Q12 20 16 14",
                SwipeAction.PHRASES to "M3 4H21V17H12L6 21V17H3ZM8 9H16M8 13H13",
                SwipeAction.HOME to "M4 4V20M20 12H8M14 6L8 12L14 18",
                SwipeAction.END to "M20 4V20M4 12H16M10 6L16 12L10 18",
                SwipeAction.TEXT to "M4 8V4H20V8M12 4V20M8 20H16"
            ).mapValues { PathParser.createPathFromPathData(it.value) }
        }
    }
}
