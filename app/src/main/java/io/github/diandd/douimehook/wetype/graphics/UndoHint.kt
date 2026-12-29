package io.github.diandd.douimehook.wetype.graphics

import android.graphics.Canvas
import android.graphics.Paint

internal fun drawUndoHint(
    canvas: Canvas, paint: Paint, surface: WeTypeKeyCornerCanvas,
    right: Float, top: Float, height: Float, radius: Float,
    zh: Boolean, selected: Boolean, background: Int, accent: Int, foreground: Int
) {
    val label = if (zh) {
        if (selected) "松手撤回" else "下滑撤回"
    } else {
        if (selected) "Release to undo" else "Swipe to undo"
    }
    paint.textSize = height * if (zh) .38f else .32f
    val textWidth = paint.measureText(label)
    val width = minOf(textWidth + height * 1.24f, right)
    if (width <= height * 1.24f) return
    if (textWidth > width - height * 1.24f) paint.textSize *= (width - height * 1.24f) / textWidth
    val left = right - width
    val centerY = top + height * .5f
    drawSwipePlate(canvas, surface, paint, left, top, right, top + height, radius, background, accent, selected)
    paint.color = foreground
    val icon = height * .4f
    val x = left + height * .46f
    val metrics = paint.fontMetrics
    canvas.drawText(label, left + height * .87f, centerY - (metrics.ascent + metrics.descent) / 2, paint)
    val save = canvas.save()
    try {
        canvas.translate(x, centerY)
        canvas.scale(icon, icon)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .095f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(-.54f, -.29f, .44f, .38f, -90f, 180f, false, paint)
        canvas.drawLine(-.05f, .38f, -.29f, .38f, paint)
        canvas.drawLine(-.05f, -.29f, -.47f, -.29f, paint)
        canvas.drawLine(-.47f, -.29f, -.25f, -.51f, paint)
        canvas.drawLine(-.47f, -.29f, -.25f, -.07f, paint)
    } finally {
        paint.reset()
        paint.isAntiAlias = true
        canvas.restoreToCount(save)
    }
}
