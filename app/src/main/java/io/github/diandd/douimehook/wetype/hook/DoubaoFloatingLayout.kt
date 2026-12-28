package io.github.diandd.douimehook.wetype.hook

import android.view.View
import android.view.ViewGroup
import io.github.diandd.douimehook.xposed.HookEnvironment
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.xposed.sameAs
import java.lang.reflect.Field
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Reduce the floating body only. The toolbar stays inside it and the drag
 * handle/translation strip retain their own independently measured heights. */
internal fun doubaoFloatingReduction(width: Int, height: Int): Int {
    if (width <= 0 || height <= 0) return 0
    // Keep short, wide layouts at their native size. On a normal floating
    // layout take roughly one original pair of key insets out of each row.
    return minOf(height * .075f, (height - width * .67f).coerceAtLeast(0f)).roundToInt()
}

internal object DoubaoFloatingLayout {
    private data class Measured(val body: Int, val cut: Int, val keyHeight: Int)
    private val measured = WeakHashMap<View, Measured>()

    fun reduction(keyboard: View) = measured[keyboard]?.cut ?: 0
    fun clear() = measured.clear()

    fun install(rootClass: Class<*>?) {
        val measure = rootClass?.declaredMethods?.firstOrNull {
            it.name == "onMeasure" && it.returnType == Void.TYPE &&
                it.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE)
        } ?: return
        val keyboardClass = loadClassOrNull(DoubaoKeyboard.VIEW) ?: return
        val heightField = runCatching { keyboardClass.getDeclaredField("mHeight").apply {
            isAccessible = true
        } }.getOrNull()?.takeIf { it.type == Integer.TYPE } ?: return
        HookEnvironment.registerHook(measure, "floatHeight") { chain ->
            val root = chain.thisObject as? ViewGroup ?: return@registerHook chain.proceed()
            if (!DoubaoViews.isFloating(root)) return@registerHook chain.proceed()
            measureFloating(root, heightField) { chain.proceed() }
        }
    }

    // 1.5.11 gives the floating wrapper an explicit size. It can also set
    // explicit heights on either nested container when the bottom bar changes.
    // KeyboardView.onMeasure prefers mHeight over its parent's measure spec.
    // Feed the same reduction to all of these in a single native measure pass.
    private fun measureFloating(root: ViewGroup, heightField: Field, measure: () -> Any?): Any? {
        val wrapper = DoubaoViews.find(root, "keyboard_whole_llm")?.layoutParams ?: return measure()
        val board = DoubaoViews.find(root, "keyboard_whole_board_area")?.layoutParams ?: return measure()
        val area = DoubaoViews.find(root, "keyboard_main_container_area") as? ViewGroup ?: return measure()
        val main = area.layoutParams ?: return measure()
        val width = wrapper.width.takeIf { it > 0 }
            ?: DoubaoViews.find(root, "keyboard_whole")?.layoutParams?.width ?: return measure()
        val height = wrapper.height
        val cut = doubaoFloatingReduction(width, height)
        val keyboard = mainKeyboard(area, heightField.declaringClass)
        val explicit = if (keyboard == null) 0 else {
            runCatching { heightField.getInt(keyboard) }.getOrNull() ?: return measure()
        }
        if (cut == 0 || explicit in 1..(height / 2)) {
            if (keyboard != null) measured.remove(keyboard)
            return measure()
        }
        val boardHeight = board.height
        val mainHeight = main.height
        // A subsequent host pass can feed back the height just measured.
        // Keep that size, compact auxiliary panels and MATCH/WRAP flags intact.
        val previous = keyboard?.let { measured[it] }?.takeIf { it.body == height && it.cut == cut }
        fun adjusted(original: Int): Int =
            if (original <= height / 2 || original == height - cut) original else minOf(original, height) - cut
        val adjustedKey = if (explicit == previous?.keyHeight) explicit else adjusted(explicit)
        if (keyboard != null && explicit != adjustedKey &&
            runCatching { heightField.setInt(keyboard, adjustedKey) }.isFailure) {
            measured.remove(keyboard)
            return measure()
        }
        val newBoard = adjusted(boardHeight)
        val newMain = adjusted(mainHeight)
        return try {
            wrapper.height = height - cut
            board.height = newBoard
            main.height = newMain
            val result = measure()
            if (keyboard != null && previous?.keyHeight != keyboard.measuredHeight) {
                measured[keyboard] = Measured(height, cut, keyboard.measuredHeight)
            }
            result
        } finally {
            // Restore only values still owned by this pass. Repeated measures,
            // docking and host-side layout updates must never compound the cut.
            if (wrapper.height == height - cut) wrapper.height = height
            if (board.height == newBoard) board.height = boardHeight
            if (main.height == newMain) main.height = mainHeight
            if (keyboard != null && explicit != adjustedKey && heightField.getInt(keyboard) == adjustedKey) {
                heightField.setInt(keyboard, explicit)
            }
        }
    }

    private fun mainKeyboard(area: ViewGroup, type: Class<*>): View? {
        for (index in 0 until area.childCount) {
            val child = area.getChildAt(index)
            if (type.isInstance(child)) return child
        }
        return null
    }
}
