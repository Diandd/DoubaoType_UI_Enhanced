package io.github.diandd.douimehook.wetype.hook

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import io.github.diandd.douimehook.EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS
import io.github.diandd.douimehook.MODULE_PACKAGE_NAME
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Lives in the native header, outside the paged grid and the account/status actions. */
internal object DoubaoMenu {
    private const val HOST = "com.bytedance.android.doubaoime"
    private const val LABEL = "美化设置"
    private val entries = WeakHashMap<TextView, Unit>()

    fun update(page: ViewGroup) {
        val header = DoubaoViews.find(page, "toolbox_header_container") as? FrameLayout ?: return
        val back = DoubaoViews.find(header, "btn_toolbox_back") ?: return
        val account = DoubaoViews.find(header, "btn_toolbox_account") ?: return
        val guide = DoubaoViews.find(header, "toolbox_status_guide")
        val pager = DoubaoViews.find(page, "toolbox_view_pager") ?: return
        val existing = header.findViewWithTag<TextView>(TAG)
        if (header.width == 0 || back.width == 0 || !pager.isShown) {
            existing?.visibility = View.INVISIBLE
            return
        }
        val density = header.resources.displayMetrics.density
        val gap = (8 * density).roundToInt()
        val size = minOf(header.height, back.height)
        if (size <= 0) return
        // Layout in physical bounds so end-aligned status messages and RTL both work.
        var left = header.paddingLeft
        var right = header.width - header.paddingRight
        fun reserve(view: View?) {
            if (view == null || view.visibility != View.VISIBLE || view.width <= 0) return
            val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
            val side = Gravity.getAbsoluteGravity(lp.gravity, header.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK
            if (side == Gravity.RIGHT) right = minOf(right, view.left - gap)
            else left = maxOf(left, view.right + gap)
        }
        reserve(back)
        reserve(account)
        reserve(guide)
        val available = right - left
        if (available < size) {
            existing?.visibility = View.INVISIBLE
            return
        }
        val night = WeTypeSettings.isHostDarkMode(header.resources)
        val ink = if (night) 0xFFF4F4F5.toInt() else 0xFF242526.toInt()
        val face = if (night) 0x26FFFFFF else 0xE6FFFFFF.toInt()
        val height = minOf(header.height, maxOf(size, (44 * density).roundToInt()))
        val entry = existing ?: TextView(header.context).apply {
            tag = TAG
            gravity = Gravity.CENTER
            isSingleLine = true
            setHorizontallyScrolling(false)
            includeFontPadding = false
            contentDescription = LABEL
            isFocusable = true
            setOnClickListener { open(it) }
            header.addView(this, FrameLayout.LayoutParams(size, height, Gravity.LEFT or Gravity.CENTER_VERTICAL))
            entries[this] = Unit
        }
        val lp = entry.layoutParams as FrameLayout.LayoutParams
        val icon = (size * .59f).roundToInt()
        val space = (size * .15f).roundToInt()
        val textSize = (size * .42f).coerceAtMost(15 * density)
        if (entry.textSize != textSize) entry.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        val padding = (size * .38f).roundToInt()
        val preferred = ceil(entry.paint.measureText(LABEL)).toInt() + icon + space + padding * 2 + 1
        val full = available >= preferred
        val width = if (full) preferred else size
        val x = ((header.width - width) / 2).coerceIn(left, right - width)
        if (entry.currentTextColor != ink || entry.background == null ||
            lp.width != width || lp.height != height || entry.compoundDrawablesRelative[0]?.bounds?.width() != icon) {
            val glyph = Palette(ink).apply { setBounds(0, 0, icon, icon) }
            val inset = if (full) padding else (size - icon) / 2
            entry.text = if (full) LABEL else ""
            entry.setTextColor(ink)
            entry.setCompoundDrawablesRelative(glyph, null, null, null)
            entry.compoundDrawablePadding = if (full) space else 0
            val shape = GradientDrawable().apply {
                cornerRadius = size * .5f
                setColor(face)
            }
            val ripple = RippleDrawable(ColorStateList.valueOf(if (night) 0x31FFFFFF else 0x1D000000), shape, null)
            entry.background = InsetDrawable(ripple, 0, (height - size) / 2, 0, (height - size) / 2)
            entry.setPaddingRelative(inset, 0, inset, 0)
        }
        if (lp.width != width || lp.leftMargin != x || lp.height != height) {
            lp.width = width
            lp.height = height
            lp.leftMargin = x
            entry.layoutParams = lp
        }
        entry.visibility = View.VISIBLE
    }

    private const val TAG = "$MODULE_PACKAGE_NAME.menu.appearance"

    private fun open(view: View) {
        val intent = Intent().setClassName(HOST, "$HOST.activity.SettingsActivityNext")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS, true)
        runCatching { view.context.startActivity(intent) }.onFailure {
            Toast.makeText(view.context, "未能打开美化设置，请从豆包「关于」页进入", Toast.LENGTH_LONG).show()
        }
    }

    fun release() {
        entries.keys.toList().forEach {
            it.setOnClickListener(null)
            (it.parent as? ViewGroup)?.removeView(it)
        }
        entries.clear()
    }

    /** Original 24-unit palette outline, with three paint wells and a thumb cutout. */
    private class Palette(ink: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            strokeWidth = 1.9f
            strokeJoin = Paint.Join.ROUND
        }
        private val outline = Path().apply {
            moveTo(12f, 2.6f)
            cubicTo(6.6f, 2.6f, 2.4f, 6.7f, 2.4f, 12f)
            cubicTo(2.4f, 17.4f, 6.8f, 21.5f, 12.1f, 21.5f)
            cubicTo(14.2f, 21.5f, 15.2f, 20f, 14.3f, 18.1f)
            cubicTo(13.3f, 16f, 14.6f, 14.8f, 16.4f, 14.8f)
            lineTo(18f, 14.8f)
            cubicTo(20.4f, 14.8f, 21.6f, 13.2f, 21.6f, 11f)
            cubicTo(21.6f, 6.5f, 17.1f, 2.6f, 12f, 2.6f)
            close()
        }
        override fun draw(canvas: Canvas) {
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            paint.style = Paint.Style.STROKE
            canvas.drawPath(outline, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(7.2f, 11.4f, 1.48f, paint)
            canvas.drawCircle(10.8f, 7.6f, 1.48f, paint)
            canvas.drawCircle(16.1f, 9f, 1.48f, paint)
            canvas.restoreToCount(save)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
