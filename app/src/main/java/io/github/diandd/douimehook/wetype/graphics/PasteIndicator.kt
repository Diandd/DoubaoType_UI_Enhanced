package io.github.diandd.douimehook.wetype.graphics

import android.content.ClipboardManager
import android.view.View
import java.lang.ref.WeakReference

/** Observe availability only while a paste underline is visible. Never request the clip. */
internal class PasteIndicator : ClipboardManager.OnPrimaryClipChangedListener, View.OnAttachStateChangeListener {
    private var target: WeakReference<View>? = null
    private var manager: ClipboardManager? = null
    private var changed: ((Boolean) -> Unit)? = null
    private var available = false

    fun observe(view: View, onChange: ((Boolean) -> Unit)? = null): Boolean {
        if (target?.get() === view) return available
        stop()
        if (!view.isAttachedToWindow || !view.isShown) return false
        val clipboard = view.context.getSystemService(ClipboardManager::class.java) ?: return false
        target = WeakReference(view)
        manager = clipboard
        changed = onChange
        view.addOnAttachStateChangeListener(this)
        runCatching { clipboard.addPrimaryClipChangedListener(this) }
        available = hasClip()
        return available
    }

    private fun hasClip() = runCatching { manager?.hasPrimaryClip() == true }.getOrDefault(false)

    override fun onPrimaryClipChanged() {
        val view = target?.get()
        if (view == null || !view.isShown) return stop()
        val next = hasClip()
        if (available != next) {
            available = next
            changed?.invoke(next) ?: view.postInvalidateOnAnimation()
        }
    }

    override fun onViewAttachedToWindow(view: View) = Unit
    override fun onViewDetachedFromWindow(view: View) = stop()

    fun stop() {
        if (manager == null) return
        runCatching { manager?.removePrimaryClipChangedListener(this) }
        target?.get()?.removeOnAttachStateChangeListener(this)
        manager = null
        changed = null
        target = null
        available = false
    }
}
