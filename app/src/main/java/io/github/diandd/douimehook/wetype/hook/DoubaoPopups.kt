package io.github.diandd.douimehook.wetype.hook

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.PopupWindow
import io.github.diandd.douimehook.xposed.*
import java.util.WeakHashMap

/** Only windows created by the IME. No system-wide PopupWindow or Canvas hooks. */
internal object DoubaoPopups : View.OnAttachStateChangeListener {
    private const val BASE = "com.bytedance.android.input."
    private const val POP = BASE + "popup."
    private const val MENU = "com.bytedance.common_biz.tool_bar.view.widgets.CandidateActionMenuView"
    private const val TOAST = BASE + "keyboard.CustomToolbar.CandidatePinToastView"
    private enum class Kind { GUIDE, ASSISTANT, BACKSPACE, PREVIEW, DOWNLOAD }
    private class Binding(val kind: Kind) {
        val surfaces = DoubaoSurfaces()
        var boardWidth = 0
    }
    private val bindings = WeakHashMap<View, Binding>()

    fun install() {
        for (name in listOf(MENU, TOAST)) hookPaint(name)
        // Guide windows can be opened from KeyboardJni without going through
        // the IME window manager. a(boolean) configures their leading icon.
        loadClassOrNull(POP + "i")?.declaredMethods?.firstOrNull {
            it.name == "a" && it.returnType == Void.TYPE && it.parameterTypes.sameAs(java.lang.Boolean.TYPE)
        }?.hookAfter { p -> bindWindow(p.thisObject as PopupWindow) }
        loadClassOrNull(BASE + "keyboard.aichat.AiChatMenuView")?.declaredMethods?.firstOrNull {
            it.name == "i" && it.returnType == Void.TYPE && it.parameterTypes.sameAs(Integer.TYPE)
        }?.hookAfter { p ->
            val popup = p.thisObject?.getObjectAs<PopupWindow>("m") ?: return@hookAfter
            if (popup.isShowing) bindWindow(popup)
        }
        loadClassOrNull(POP + "BackspaceSwipeWindow")?.declaredMethods?.firstOrNull {
            it.name == "j" && it.returnType == Void.TYPE &&
                it.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE, java.lang.Boolean.TYPE)
        }?.hookAfter { p ->
            val popup = p.thisObject as PopupWindow
            if (popup.isShowing) bindWindow(popup)
        }
        loadClassOrNull(POP + "h")?.declaredMethods?.firstOrNull {
            it.name == "b" && it.returnType == Void.TYPE && it.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE)
        }?.hookAfter { p ->
            val popup = p.thisObject as PopupWindow
            if (popup.isShowing) (popup.contentView?.parent as? View)?.let { bind(it, Kind.PREVIEW) }
        }
    }

    // Both components paint only their background in onDraw. Tint that paint
    // for the duration of the original method, retaining the arrow and shadow.
    private fun hookPaint(name: String) {
        val owner = loadClassOrNull(name) ?: return
        val method = owner.declaredMethods.firstOrNull {
            it.name == "onDraw" && it.parameterTypes.sameAs(Canvas::class.java)
        } ?: return
        val field = runCatching { owner.getDeclaredField("b").apply { isAccessible = true } }.getOrNull() ?: return
        if (field.type != Paint::class.java) return
        HookEnvironment.registerHook(method, "bubble") { chain ->
            val view = chain.thisObject as? View ?: return@registerHook chain.proceed()
            val paint = field.get(view) as? Paint ?: return@registerHook chain.proceed()
            withBubblePaint(view, paint) { chain.proceed() }
        }
    }

    private fun withBubblePaint(view: View, paint: Paint, draw: () -> Any?): Any? {
        if (paint.colorFilter != null) return draw()
        val color = DoubaoSurfaceStyle(view).bubble
        paint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        return try { draw() } finally { paint.colorFilter = null }
    }

    fun bindWindow(window: PopupWindow) {
        val page = window.contentView as? ViewGroup ?: return
        fun has(name: String) = DoubaoViews.find(page, name) != null
        val kind = when {
            has("layout_popup_container") && has("popup_content_text") -> Kind.GUIDE
            has("aichat_menu_tab_chat") && has("aichat_menu_tab_baike") -> Kind.ASSISTANT
            has("backspace_container") && has("image_view") -> Kind.BACKSPACE
            has("offline_reminder_wifi") && has("ll_alert_content") -> Kind.DOWNLOAD
            else -> return // Native permission, login and update dialogs stay intact.
        }
        // BackspaceSwipeWindow.d is the same keyboard area used to position
        // the popup. Its own 226dp shadow bitmap is not a keyboard width.
        val width = if (kind == Kind.BACKSPACE) {
            runCatching { window.getObjectAs<View>("d")?.width }.getOrNull() ?: 0
        } else 0
        bind(page, kind, width)
    }

    private fun bind(view: View, kind: Kind, boardWidth: Int = 0) {
        val binding = bindings.getOrPut(view) {
            view.addOnAttachStateChangeListener(this)
            Binding(kind)
        }
        binding.boardWidth = boardWidth.takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels
        apply(view, binding)
    }

    private fun apply(root: View, binding: Binding) {
        val style = DoubaoSurfaceStyle(root)
        val skins = binding.surfaces
        skins.begin()
        when (binding.kind) {
            Kind.GUIDE -> skins.apply(DoubaoViews.find(root, "layout_popup_container"), style, floating = true)
            Kind.ASSISTANT -> skins.apply(root, style, floating = true, plain = true)
            Kind.DOWNLOAD -> {
                skins.apply(root, style, floating = true)
                skins.apply(DoubaoViews.find(root, "ll_alert_content"), style)
            }
            Kind.PREVIEW -> skins.apply(root, style, floating = true)
            Kind.BACKSPACE -> {
                // The first child is a bitmap of a white panel with a large
                // baked-in shadow. The adjacent selector owns the actual hit box.
                val page = root as ViewGroup
                val image = page.getChildAt(0) as? ImageView
                val button = DoubaoViews.find(page, "backspace_container")
                if (image != null && image.drawable == null && button?.parent === page &&
                    skins.swipeHint(button, style, binding.boardWidth)) skins.hideImage(image)
            }
        }
        skins.finish()
    }

    override fun onViewAttachedToWindow(v: View) {
        val binding = bindings[v] ?: return
        runCatching { apply(v, binding) }.onFailure { Log.e(it) }
    }
    override fun onViewDetachedFromWindow(v: View) {
        bindings.remove(v)?.surfaces?.finish(all = true)
        v.removeOnAttachStateChangeListener(this)
    }

    fun refresh() {
        bindings.forEach { (view, binding) -> if (view.isAttachedToWindow) apply(view, binding) }
    }

    fun release() { bindings.keys.toList().forEach(::onViewDetachedFromWindow) }
}
