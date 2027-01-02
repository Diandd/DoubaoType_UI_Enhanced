package io.github.diandd.douimehook.wetype.hook

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.MotionEvent
import io.github.diandd.douimehook.wetype.settings.SwipeLayout
import android.view.View
import android.view.inputmethod.EditorInfo
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.xposed.sameAs

/** Host 1.5.11's toolbar uses these same board ordinals and function key. */
internal class DoubaoActions private constructor(private val jni: Class<*>, boards: Class<*>) {
    private val keyClick by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { HostKeyClick(jni) }.getOrNull()
    }
    private val feedback by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { HostKeyFeedback(jni.classLoader) }.getOrNull()
    }

    fun feedback(view: View, undo: Boolean = false) {
        // Use one path per press. A silent result can be the user's preference.
        runCatching {
            val click = if (undo) null else keyClick
            if (click != null) click.play()
            else feedback?.play(undo) ?: view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private val instance = jni.getMethod("getKeyboardJni")
    private val type = jni.getMethod("getCurrentKbdType")
    private val switch = jni.getMethod("switchKeyboard", Integer.TYPE)
    private val back = jni.getMethod("switchToMainKeyboard")
    private val function = jni.getMethod("DoFunctionKey", Integer.TYPE)
    private val emoji = jni.getField("KEY_EMOJI")
    private val constants = boards.enumConstants!!.map { (it as Enum<*>).name }
    private val numbers = constants.indexOf("kNumber").also { require(it >= 0) }
    private val symbols = constants.indexOf("kSymbol").also { require(it >= 0) }
    private val host = jni.getDeclaredField("mImeService").apply { isAccessible = true }
    private val editorAction = jni.getDeclaredField("mCurrentEditboxAction").apply { isAccessible = true }
    private val preedit = jni.getMethod("hasPreedit")
    private val preeditText = runCatching { jni.getMethod("getPreeditText") }.getOrNull()
    private val typing = runCatching { jni.getMethod("isTypingInput") }.getOrNull()
    private val empty = jni.getMethod("isCurrentInputBoxEmpty")
    private val password = jni.getField("mCurrentEditboxIsPasswordType")
    private fun current() = instance.invoke(null)

    fun service() = host.get(null) as? InputMethodService
    // hasPreedit only checks the editor's composing span. With pinyin in
    // the candidate bar, the engine owns the pending input instead.
    fun composing() = preedit.invoke(null) == true || typing?.invoke(current()) == true

    fun pinyinPreedit(): String? = when (constants.getOrNull(type.invoke(current()) as Int)) {
        "kPinyin26", "kPinyin9" -> preeditText?.invoke(null) as? String
        else -> null
    }

    fun swipeLayout() = SwipeLayout.fromHost(constants.getOrNull(type.invoke(current()) as Int))

    fun openPanel(key: String) {
        function.invoke(null, jni.getField(key).getInt(null))
    }

    fun englishKeyboard() = constants.getOrNull(type.invoke(current()) as Int) == "kEnglish26"

    fun secure() = password.get(null) == true

    // A collapsed selection at offset zero does not imply an empty field.
    fun hasText() = runCatching { empty.invoke(current()) == false }.getOrDefault(false)

    fun board(): DoubaoBoard = when (constants.getOrNull(type.invoke(current()) as Int)) {
        "kPinyin26", "kEnglish26", "kWubi" -> DoubaoBoard.ALPHABET
        "kNumber", "kNumberFrom26" -> DoubaoBoard.NUMBERS
        else -> DoubaoBoard.OTHER
    }

    fun customizableBoard(): DoubaoBoard {
        if (secure()) return DoubaoBoard.OTHER
        val input = service()?.currentInputEditorInfo?.inputType ?: return DoubaoBoard.OTHER
        return when (input and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME ->
                DoubaoBoard.OTHER
            else -> board()
        }
    }

    fun disabledSend(key: DoubaoKeyFaces.Face): Boolean {
        val service = service() ?: return false
        val info = service.currentInputEditorInfo ?: return false
        val action = editorAction.getInt(null)
        val send = key.caption == KeyCaption.SEND || action == EditorInfo.IME_ACTION_SEND ||
            info.imeOptions and (EditorInfo.IME_MASK_ACTION or EditorInfo.IME_FLAG_NO_ENTER_ACTION) ==
                EditorInfo.IME_ACTION_SEND
        if (!send && !key.dimArrow) return false
        if (composing() || (!key.dimArrow && empty.invoke(current()) != true)) return false
        // Do not eat an active Send when the native model has not caught up with the editor.
        if (secure()) return key.dimArrow && empty.invoke(current()) == true
        val connection = service.currentInputConnection ?: return key.dimArrow
        val surrounding = connection.getSurroundingText(1, 1, 0) ?: return key.dimArrow
        return suppressEmptySend(send, key.dimArrow, false,
            surrounding.text.isEmpty() && surrounding.offset <= 0)
    }

    fun perform(action: KeyCommand) {
        when (action) {
            KeyCommand.NUMBERS -> switch.invoke(current(), numbers)
            KeyCommand.SYMBOLS -> switch.invoke(current(), symbols)
            KeyCommand.BACK -> back.invoke(current())
            KeyCommand.EMOJI -> function.invoke(null, emoji.getInt(null))
            else -> Unit
        }
    }

    companion object {
        const val JNI = "com.bytedance.android.doubaoime.KeyboardJni"
        fun resolve(): DoubaoActions? {
            val jni = loadClassOrNull(JNI) ?: return null
            val boards = loadClassOrNull(JNI + "\$InputBoardType") ?: return null
            return runCatching { DoubaoActions(jni, boards) }.getOrNull()
        }
    }
}

/** 1.5.11's 123 and Back caps use keyboard sound with function-key vibration.
 * PlayKeyClick expects ordinals from the host's own two independent enums. */
internal class HostKeyClick(jni: Class<*>) {
    private val dispatch = jni.getMethod("PlayKeyClick", Integer.TYPE, Integer.TYPE)
    private val sound = ordinal(jni, "KeySound", "KEYBOARD")
    private val vibrate = ordinal(jni, "KeyVibrate", "FUNCTION")

    private fun ordinal(jni: Class<*>, type: String, name: String): Int {
        val category = Class.forName("com.bytedance.android.input.keyboard.UserInteractiveManagerNext\$$type",
            false, jni.classLoader)
        return (category.getField(name).get(null) as Enum<*>).ordinal
    }

    fun play() {
        dispatch.invoke(null, sound, vibrate)
    }
}

/** The undo gesture has its own confirmation effect. This dispatcher also
 * supports host versions without the native keyboard's PlayKeyClick entry. */
private class HostKeyFeedback(loader: ClassLoader?) {
    private val manager = Class.forName("com.bytedance.android.input.keyboard.UserInteractiveManagerNext", false, loader)
    private val sound = Class.forName(manager.name + "\$KeySound", false, loader)
    private val vibrate = Class.forName(manager.name + "\$KeyVibrate", false, loader)
    private val effect = Class.forName("com.bytedance.android.input.common.VibrationController\$VibrationType", false, loader)
    private val instance = manager.fields.single { it.type == manager && java.lang.reflect.Modifier.isStatic(it.modifiers) }.get(null)
    private val dispatch = manager.declaredMethods.single { method ->
        java.lang.reflect.Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
            method.parameterTypes.sameAs(manager, sound, vibrate, effect,
                java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, Integer.TYPE)
    }
    private fun args(tone: String, strength: String, type: String) = arrayOf(
        instance, sound.getField(tone).get(null), vibrate.getField(strength).get(null),
        effect.getField(type).get(null), false, false, 24
    )
    private val key = args("KEYBOARD", "FUNCTION", "KEY_FUNCTION")
    private val confirm = args("DELETE", "STANDARD", "CONFIRM")
    fun play(undo: Boolean) {
        val arguments = if (undo) confirm else key
        dispatch.invoke(null, *arguments)
    }
}

/** Swallow the complete gesture only when its first pointer owns a shortcut.
 * Dragging away and additional pointers cancel it. No synthetic editor events. */
internal class ShortcutTouch {
    private var active: KeySlot? = null
    private var cancelled = false
    private var board = DoubaoBoard.OTHER
    private val nativeOffsets = mutableMapOf<Int, Float>()
    val highlight get() = active?.takeUnless { cancelled || it.action == KeyCommand.DISABLED }

    fun clear() {
        active = null
        nativeOffsets.clear()
    }

    // Keep the native comma picker, space gestures and feedback. Translate each
    // finger from its initial cap for the entire gesture, even after a redraw.
    fun nativeEvent(event: MotionEvent, faces: DoubaoKeyFaces, layout: List<KeySlot>): MotionEvent? {
        val action = event.actionMasked
        val index = event.actionIndex
        if (action == MotionEvent.ACTION_DOWN) nativeOffsets.clear()
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) &&
            layout.any { it.action == KeyCommand.NATIVE }) {
            val x = event.getX(index)
            val y = event.getY(index)
            val key = layout.slotAt(faces.hit(x, y), x, y)
            if (key?.action == KeyCommand.NATIVE) {
                val dx = key.original.cx - (key.x + key.right) * .5f
                val target = (x + dx).coerceIn(key.original.left.toFloat(), key.original.right - 1f)
                nativeOffsets[event.getPointerId(index)] = target - x
            }
        }
        if (nativeOffsets.isEmpty()) return null
        val copy = if (event.pointerCount == 1) {
            // A cancellation synthesized by the system can carry a different ID.
            val offset = nativeOffsets[event.getPointerId(0)] ?: 0f
            MotionEvent.obtain(event).apply { offsetLocation(offset, 0f) }
        } else {
            // Do not shift a second finger typing on a different row.
            val properties = Array(event.pointerCount) { i ->
                MotionEvent.PointerProperties().also { event.getPointerProperties(i, it) }
            }
            val coords = Array(event.pointerCount) { i ->
                MotionEvent.PointerCoords().also {
                    event.getPointerCoords(i, it)
                    it.x += nativeOffsets[properties[i].id] ?: 0f
                }
            }
            MotionEvent.obtain(event.downTime, event.eventTime, event.action, event.pointerCount,
                properties, coords, event.metaState, event.buttonState, event.xPrecision, event.yPrecision,
                event.deviceId, event.edgeFlags, event.source, event.flags)
        }
        when (action) {
            MotionEvent.ACTION_POINTER_UP -> nativeOffsets.remove(event.getPointerId(index))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> nativeOffsets.clear()
        }
        return copy
    }

    fun handle(
        event: MotionEvent, view: View, faces: DoubaoKeyFaces, layout: List<KeySlot>,
        page: DoubaoBoard, actions: DoubaoActions
    ): Boolean {
        val what = event.actionMasked
        if (what == MotionEvent.ACTION_DOWN) {
            clear()
            val x = event.x
            val y = event.y
            val key = faces.hit(x, y)
            val slot = layout.slotAt(key, x, y)
            val original = key ?: slot?.original ?: return false
            val command = when {
                slot != null -> slot.action
                faces.isSendKey(original, view.width, view.height) && actions.disabledSend(original) -> KeyCommand.DISABLED
                else -> return false
            }
            if (command == KeyCommand.COMBINED || command == KeyCommand.NATIVE) return false
            if (command == KeyCommand.ENTER && !actions.disabledSend(original)) return false
            if (slot != null && actions.customizableBoard() != page) return false
            active = if (command == KeyCommand.ENTER || command == KeyCommand.DISABLED)
                KeySlot(original.left, original.top, original.right, original.bottom, KeyCommand.DISABLED, original)
            else slot
            board = page
            cancelled = false
            faces.cancel()
            if (highlight != null) actions.feedback(view)
            view.invalidate()
            return true
        }
        val down = active ?: return false
        val slop = minOf(down.width, down.height) * .18f
        if (event.pointerCount != 1 || event.x < down.x - slop || event.x >= down.right + slop ||
            event.y < down.y - slop || event.y >= down.bottom + slop) cancelled = true
        if (what == MotionEvent.ACTION_UP || what == MotionEvent.ACTION_CANCEL) {
            clear()
            if (what == MotionEvent.ACTION_UP && !cancelled && down.action != KeyCommand.DISABLED &&
                view.isShown && page == board) {
                runCatching { if (actions.customizableBoard() == board) actions.perform(down.action) }
            }
        }
        if (cancelled || active == null) view.invalidate()
        return true
    }
}
