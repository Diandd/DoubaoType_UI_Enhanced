package io.github.diandd.douimehook.wetype.graphics

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import io.github.diandd.douimehook.wetype.hook.doubaoKeyRadius

/** Keep the neutral key visible around the selected action, including at maximum rounding. */
internal fun drawSwipePlate(
    canvas: Canvas, surface: WeTypeKeyCornerCanvas, paint: Paint,
    left: Float, top: Float, right: Float, bottom: Float, radius: Float,
    background: Int, accent: Int, selected: Boolean
) {
    val target = surface.target
    surface.target = canvas
    try {
        paint.color = background
        surface.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        if (!selected) return
        val inset = minOf(right - left, bottom - top) * .09f
        val inner = (radius - inset).coerceAtLeast(0f)
        paint.color = accent
        surface.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset, inner, inner, paint)
    } finally {
        surface.target = target
    }
}

/** Only replaces the native selector artwork. Its view still owns selection, text and hit testing. */
internal class SwipeHintBackground(private val accent: Int) : Drawable() {
    private val surface = WeTypeKeyCornerCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var boardWidth = 0
    private var keyCorner = 0
    private var plate = 0
    private var selected = false
    private var opacity = 255

    fun update(boardWidth: Int, keyCorner: Int, plate: Int) {
        if (this.boardWidth == boardWidth && this.keyCorner == keyCorner && this.plate == plate) return
        this.boardWidth = boardWidth
        this.keyCorner = keyCorner
        this.plate = plate
        invalidateSelf()
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val active = android.R.attr.state_selected in state
        if (active == selected) return false
        selected = active
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val radius = doubaoKeyRadius(keyCorner, boardWidth, b.width().toFloat(), b.height().toFloat())
        val save = if (opacity < 255) canvas.saveLayerAlpha(null, opacity) else -1
        try {
            drawSwipePlate(canvas, surface, paint, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(),
                b.bottom.toFloat(), radius, plate, accent, selected)
        } finally {
            if (save >= 0) canvas.restoreToCount(save)
        }
    }

    override fun setAlpha(alpha: Int) {
        if (opacity != alpha) {
            opacity = alpha
            invalidateSelf()
        }
    }

    override fun getAlpha() = opacity

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
