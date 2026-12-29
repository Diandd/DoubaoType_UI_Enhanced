package io.github.diandd.douimehook.wetype.hook

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isGone
import io.github.diandd.douimehook.wetype.graphics.SfSymbols
import io.github.diandd.douimehook.wetype.graphics.WeTypeKeyCornerCanvas
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** History overlays the first item of two scrollable TabLayouts. Move all three
 * starts together, leaving their end constraints and the Send button alone. */
internal class DoubaoEmojiBar {
    private var installed: WeakReference<BackKey>? = null

    fun update(page: ViewGroup?) {
        val assets = DoubaoKeyboard.fonts
        if (page !is FrameLayout || assets == null || !WeTypeSettings.readProfilesXposed().emojiKey) {
            clear()
            return
        }
        val panel = DoubaoViews.find(page, "emoji_layout") as? ViewGroup ?: return clear()
        val recent = DoubaoViews.find(panel, "btn_history") ?: return clear()
        val close = DoubaoViews.find(panel, "btn_close") ?: return clear()
        val emoji = DoubaoViews.find(panel, "emoji_tab") ?: return clear()
        val faces = DoubaoViews.find(panel, "kaomoji_tab") ?: return clear()
        val send = DoubaoViews.find(panel, "btn_send") ?: return clear()
        if (panel.parent !== page || !recent.isShown || recent.width <= 0 || recent.height <= 0 ||
            !close.hasOnClickListeners() || (emoji.visibility != View.VISIBLE && faces.visibility != View.VISIBLE) ||
            listOf(recent, emoji, faces).any { it.parent !== panel || it.layoutParams !is ViewGroup.MarginLayoutParams }
        ) return clear()

        val gap = (recent.height * .14f).roundToInt()
        val end = if (send.isGone) 0 else send.width
        val room = panel.width - panel.paddingLeft - panel.paddingRight - end
        // Retain space for Recent and one full category. The phone layout has
        // no outer margin, whereas the landscape layout already includes one.
        val available = room - recent.width * 2 - gap
        if (available < recent.height) return clear()
        val edge = minOf(recent.height * .4f, panel.width * .034f).roundToInt()
        val inset = (edge - panel.paddingStart).coerceIn(0, available - recent.height)
        val width = minOf(recent.width, available - inset)
        val old = installed?.get()
        val key = if (old?.parent === page && old.recent === recent) old else {
            clear()
            BackKey(page, assets, close, recent, emoji, faces).also {
                installed = WeakReference(it)
                page.addView(it, FrameLayout.LayoutParams(recent.width, recent.height, Gravity.START or Gravity.TOP))
            }
        }
        val x = if (page.layoutDirection == View.LAYOUT_DIRECTION_RTL) page.width - panel.right else panel.left
        key.position(x + panel.paddingStart + inset - page.paddingStart, panel.top + recent.top - page.paddingTop,
            width, recent.height, inset + width + gap)
    }

    fun clear() {
        installed?.get()?.remove()
        installed = null
    }

    private class Start(private val view: View) {
        private var original = 0
        private var applied: Int? = null

        fun reserve(space: Int) {
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            // Doubao rewrites these parameters on a resize. A repeated layout must
            // neither accumulate the offset nor undo a newer margin on detach.
            val current = params.marginStart
            if (current != applied) original = current
            val target = original + space
            applied = target
            if (current == target) return
            params.marginStart = target
            view.layoutParams = params
        }
    }

    private class BackKey(
        private val page: FrameLayout, private val assets: AssetManager, close: View,
        val recent: View, emoji: View, faces: View
    ) : View(page.context) {
        private val starts = listOf(Start(recent), Start(emoji), Start(faces))
        private val surface = WeTypeKeyCornerCanvas()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()

        init {
            contentDescription = if (resources.configuration.locales[0].language == "zh") "返回" else "Back"
            isFocusable = true
            isSoundEffectsEnabled = false
            // The host's close listener restores the previous keyboard and provides feedback once.
            setOnClickListener { if (close.isEnabled) close.callOnClick() }
        }

        fun position(start: Int, top: Int, width: Int, height: Int, reserved: Int) {
            starts.forEach { it.reserve(reserved) }
            val params = layoutParams as FrameLayout.LayoutParams
            if (params.marginStart != start || params.topMargin != top || params.width != width || params.height != height) {
                params.marginStart = start
                params.topMargin = top
                params.width = width
                params.height = height
                layoutParams = params
            }
            invalidate()
        }

        fun remove() {
            starts.forEach { it.reserve(0) }
            (parent as? ViewGroup)?.removeView(this)
        }

        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            val radius = doubaoKeyRadius(WeTypeSettings.getKeyCornerRadiusXposed(resources),
                page.width, box.width(), box.height())
            paint.color = WeTypeSettings.getAppearanceColorXposed("theme_color", resources)
            surface.target = canvas
            try {
                surface.drawRoundRect(box, radius, radius, paint)
                if (isPressed) {
                    paint.color = 0x32000000
                    surface.drawRoundRect(box, radius, radius, paint)
                }
            } finally {
                surface.target = null
            }
            SfSymbols.drawSymbol(canvas, assets, "arrow.left", box, height * .45f, Color.WHITE, fitFraction = .78f)
        }
    }
}
