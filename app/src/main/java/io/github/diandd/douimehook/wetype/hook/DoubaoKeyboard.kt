package io.github.diandd.douimehook.wetype.hook

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.graphics.*
import android.os.SystemClock
import android.util.Xml
import android.view.MotionEvent
import kotlin.math.roundToInt
import android.view.View
import io.github.diandd.douimehook.wetype.graphics.SwipePainter
import io.github.diandd.douimehook.wetype.graphics.PasteIndicator
import io.github.diandd.douimehook.wetype.graphics.drawUndoHint
import io.github.diandd.douimehook.wetype.graphics.SfSymbols
import io.github.diandd.douimehook.wetype.graphics.KeyboardFonts
import io.github.diandd.douimehook.wetype.graphics.WeTypeKeyCornerCanvas
import io.github.diandd.douimehook.wetype.settings.*
import io.github.diandd.douimehook.xposed.*
import org.xmlpull.v1.XmlPullParser
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/** UI adapter for the Canvas callbacks exposed by the Android IME's native keyboard. */
internal object DoubaoKeyboard {
    const val VIEW = "com.bytedance.android.input.keyboard.KeyboardView"
    private val palette = DoubaoPalette()
    private val gridLabels = setOf(DoubaoLabel.GROUP, DoubaoLabel.DIGIT, DoubaoLabel.FUNCTION, DoubaoLabel.SYMBOL)
    private var actions: DoubaoActions? = null
    private var bitmapField: Field? = null
    private var windowField: Field? = null
    private var canvasField: Field? = null
    private var scaleField: Field? = null
    private var softScaleField: Field? = null
    private var dirtyField: Field? = null
    private var invalidateRect: Method? = null
    var fonts: AssetManager? = null
        private set
    private class RenderState(val floating: Boolean) {
        var sampledSize = false
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val surface = WeTypeKeyCornerCanvas()
        val keys = DoubaoKeyFaces()
        val shortcuts = ShortcutTouch()
        val letterSwipe = DoubaoLetterSwipe()
        val swipePainter = SwipePainter()
        val paste = PasteIndicator()
        fun dispose() {
            paste.stop()
            letterSwipe.clear()
        }
        var page = DoubaoBoard.OTHER
        var slots: List<KeySlot> = emptyList()
        val clear = Paint().apply { blendMode = BlendMode.CLEAR }
        val rail = Rect()
        var narrowRail = false
        var pane: NinePane? = null
        fun x(value: Float) = pane?.x(value) ?: value
        val tip = RectF()
        val compactTip = RectF()
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = Rect()
        val metrics = Paint.FontMetricsInt()
        val overlay = Paint(Paint.ANTI_ALIAS_FLAG)
    }
    private val states = WeakHashMap<View, RenderState>()

    fun canSplitCandidates() = runCatching {
        val host = actions ?: return@runCatching false
        val info = host.service()?.currentInputEditorInfo ?: return@runCatching false
        !host.secure() && letterShortcutsAllowed(info.inputType, info.imeOptions)
    }.getOrDefault(false)

    fun prepare(context: Context) {
        for (skin in listOf("light", "dark", "transparent")) {
            val file = if (skin == "light") "colors.xml" else skin + "_colors.xml"
            runCatching {
                context.assets.open("skin/default/values/$file").use { input ->
                    val xml = Xml.newPullParser().apply { setInput(input, "UTF-8") }
                    while (xml.next() != XmlPullParser.END_DOCUMENT) {
                        if (xml.eventType != XmlPullParser.START_TAG || xml.name != "color") continue
                        val name = xml.getAttributeValue(null, "name") ?: continue
                        val argb = doubaoArgb(xml.nextText()) ?: continue
                        palette.register(name, argb, skin)
                    }
                }
            }.onFailure { Log.e("Doubao: unavailable skin $file") }
        }
    }

    fun install(moduleAssets: () -> AssetManager) {
        val type = loadClassOrNull(VIEW) ?: return
        fonts = runCatching { moduleAssets() }.getOrNull()
        fun field(name: String) = runCatching { type.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
        actions = DoubaoActions.resolve()
        runCatching {
            SwipeEditor.install(actions) {
                states.keys.forEach { if (it.isShown) it.postInvalidateOnAnimation() }
            }
        }.onFailure { Log.e(it) }
        bitmapField = field("mBitmapBuffer")
        windowField = field("mWindowName")
        canvasField = field("mCurrentCanvas")
        scaleField = field("mScale")
        softScaleField = field("mSoftKeyboardScale")
        dirtyField = field("mDirty")
        invalidateRect = type.declaredMethods.find { it.name == "invalidateRect" && it.parameterTypes.sameAs(Rect::class.java) }
            ?.apply { isAccessible = true }
        for (method in type.declaredMethods) {
            if (method.name == "onTouchEvent" && method.returnType == java.lang.Boolean.TYPE &&
                method.parameterTypes.sameAs(MotionEvent::class.java)) {
                HookEnvironment.registerHook(method, "keyboard-touch") { chain ->
                    val view = chain.thisObject as View
                    val raw = chain.args[0] as MotionEvent
                    val state = states[view]
                    val projected = if (state?.letterSwipe?.replaying == true) null else state?.pane?.touch(raw)
                    val event = projected ?: raw
                    var mapped: MotionEvent? = null
                    try {
                        val host = actions
                        if (state != null && host != null && windowField?.get(view) == "soft_view") {
                            if (state.letterSwipe.touch(view, event, state.keys, host) { cancel ->
                                    chain.proceed(arrayOf<Any?>(cancel))
                                }) return@registerHook true
                            if (DoubaoDeleteUndo.touch(view, event, state.keys, host) { cancel ->
                                    chain.proceed(arrayOf<Any?>(cancel))
                                }) return@registerHook true
                            if (runCatching {
                                state.shortcuts.handle(event, view, state.keys, state.slots, state.page, host)
                            }.getOrDefault(false)) return@registerHook true
                        }
                        mapped = state?.shortcuts?.nativeEvent(event, state.keys, state.slots)
                        val native = mapped ?: event
                        val result = if (native === raw) chain.proceed() else chain.proceed(arrayOf<Any?>(native))
                        if (result == true || event.actionMasked != MotionEvent.ACTION_DOWN) touch(view, native)
                        result
                    } finally {
                        mapped?.recycle()
                        projected?.recycle()
                    }
                }
            }
            if (method.returnType != Void.TYPE) continue
            val signature = method.parameterTypes.joinToString(",") { it.simpleName }
            when (method.name) {
                "onDraw" -> if (signature == "Canvas") {
                    HookEnvironment.registerHook(method, "keyboard-draw") { chain ->
                        drawKeyboard(chain.thisObject as View, chain.args[0] as Canvas) { chain.proceed() }
                    }
                }
                "onVisibilityChanged" -> if (signature == "View,int") method.hookAfter { p ->
                    val view = p.thisObject as View
                    if (p[1] != View.VISIBLE) {
                        states[view]?.shortcuts?.clear()
                        states[view]?.letterSwipe?.clear()
                        states[view]?.paste?.stop()
                        if (states[view]?.keys?.cancel() == true) view.invalidate()
                    }
                }
                "onSizeChanged" -> if (signature == "int,int,int,int") method.hookBefore { p ->
                    states.remove(p.thisObject as View)?.dispose()
                }
                "fillRect" -> if (signature in setOf("int,int,int,int,int,float,boolean",
                    "int,int,int,int,int,float,float,float,float,boolean",
                    "int,int,int,int,int,int,boolean,float,float,float,float")) method.hookBefore(::fill)
                "generateClip" -> if (signature == "int,int,int,int,float,float,float,float")
                    method.hookBefore(::clipRail)
                "drawRect" -> if (signature == "int,int,int,int,int,int,float") method.hookBefore {
                    if (palette.role(it[4] as Int) == FillRole.BORDER && isKey(it)) it.result = null
                }
                "drawShadow", "drawXYAxisShadow" ->
                    if (signature.startsWith("int,int,int,int,float,float,float,float,int,float")) method.hookBefore {
                        if (palette.role(it[8] as Int) == FillRole.SHADOW && isKey(it)) it.result = null
                    }
                "drawTouchTipBubble", "drawTouchTipBubbleShadow" -> {
                    val tip = "float,float,float,float,float,float,float,float,float,float,int"
                    if (signature == tip || signature == "$tip,float") method.hookBefore(::drawTip)
                }
                "drawText" -> if (signature == "String,Typeface,int,int,int,boolean,float,float,Rect,boolean")
                    method.hookBefore(::label)
                "drawLinerGradientText" -> if (signature == "String,Typeface,int,int,int,int,int,boolean,float,float,Rect,boolean")
                    method.hookBefore(::gradientLabel)
            }
        }
    }

    private fun prepareDraw(view: View) {
        val state = states[view] ?: return
        val dirty = dirtyField?.get(view) as? Rect
        if (state.pane == null || dirty?.isEmpty != true) state.tip.setEmpty()
        // Doubao can reparent a cached keyboard without changing its size.
        // Clear the native bitmap as well as the old visual/highlight geometry.
        if (state.floating != DoubaoViews.inFloatingKeyboard(view)) {
            states.remove(view)?.dispose()
            redraw(view)
            return
        }
        if (dirty != null && dirty.contains(0, 0, view.width, view.height)) {
            state.keys.beginLayout()
            state.rail.setEmpty()
        }
    }

    // For native keys observe the visual cap only, after the original handler.
    private fun touch(view: View, event: MotionEvent) {
        // The IME owns swipe gestures. Keep each highlight on the key
        // selected at pointer down, including when sliding outside the board.
        if (event.actionMasked == MotionEvent.ACTION_MOVE) return
        val keys = states[view]?.keys ?: return
        fun press(index: Int) = keys.press(event.getPointerId(index), event.getX(index), event.getY(index))
        val changed = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cleared = keys.cancel()
                press(event.actionIndex) || cleared
            }
            MotionEvent.ACTION_POINTER_DOWN -> press(event.actionIndex)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                keys.up(event.getPointerId(event.actionIndex), SystemClock.uptimeMillis())
            MotionEvent.ACTION_CANCEL -> keys.cancel()
            else -> false
        }
        if (changed) view.invalidate()
    }

    private inline fun drawKeyboard(view: View, canvas: Canvas, draw: () -> Any?): Any? {
        prepareDraw(view)
        val prefs = WeTypeSettings.readProfilesXposed()
        val customize = prefs.numberPadFirst || prefs.numberBackLeft || prefs.emojiKey
        val page = if (customize && actions != null && windowField?.get(view) == "soft_view")
            runCatching { actions?.customizableBoard() }.getOrNull() ?: DoubaoBoard.OTHER else DoubaoBoard.OTHER
        val visual = fonts != null && (page == DoubaoBoard.NUMBERS && prefs.numberBackLeft ||
            page != DoubaoBoard.OTHER && prefs.emojiKey)
        // The host keeps a partially redrawn bitmap. Isolate the blit so clearing
        // old labels never punches through the IME background or alters that bitmap.
        val target = if (prefs.wideNine != WideNineMode.DEFAULT && windowField?.get(view) == "soft_view")
            DoubaoWideNine.target(view, prefs.wideNine) else null
        val save = if (visual || target != null) canvas.saveLayer(null, null) else -1
        try {
            val result = draw()
            val state = states[view] ?: return result
            state.keys.finishLayout()
            // onSizeChanged discards this state, so re-sample after a resize or rotation.
            if (!state.floating && !state.sampledSize && windowField?.get(view) == "soft_view") {
                state.keys.singleRowHeight()?.let { height ->
                    val size = PreviewKeySize.fromPixels(height, view.width, view.resources.displayMetrics.density)
                    val app = view.context.applicationContext
                    if (size != null && app != null) {
                        state.sampledSize = true
                        view.post { runCatching { size.rememberInHost(app) } }
                    }
                }
            }
            state.page = page
            state.slots = emptyList()
            val bitmap = if (target != null || page != DoubaoBoard.OTHER)
                (bitmapField?.get(view) as? Bitmap)?.takeIf { !it.isRecycled } else null
            val rail = state.rail
            state.pane = if (target != null && bitmap != null && bitmap.width == view.width && bitmap.height == view.height)
                NinePane.fit(view.width, rail.left, rail.right, rail.top, state.keys.visibleFaces, state.pane, target) else null
            val pane = state.pane
            if (pane != null && bitmap != null) {
                if (state.tip.isEmpty) pane.endMenu()
                else if (pane.menuVisible) canvas.drawRect(state.tip, state.clear)
                canvas.drawRect(0f, pane.top.toFloat(), view.width.toFloat(), view.height.toFloat(), state.clear)
                pane.draw(canvas, bitmap, rail.left, rail.top, rail.right, rail.bottom, state.surface,
                    keyRadius(view, rail.width().toFloat(), rail.height().toFloat()), rail = true)
                for (key in state.keys.visibleFaces) if (key.visible) {
                    pane.draw(canvas, bitmap, key.left, key.top, key.right, key.bottom, state.surface, key.radius)
                }
            }
            if (page != DoubaoBoard.OTHER) {
                val options = KeyOptions(prefs.numberPadFirst, visual && prefs.numberBackLeft,
                    visual && prefs.emojiKey && (page != DoubaoBoard.NUMBERS || bitmap != null))
                state.slots = planKeySlots(page, view.width, view.height, state.keys.visibleFaces, options,
                    canMoveNative = bitmap != null)
                if (visual) drawShortcuts(view, state, canvas, bitmap)
            }
            val layout = if (prefs.shortcuts.enabled && windowField?.get(view) == "soft_view") {
                runCatching {
                    val host = actions ?: return@runCatching null
                    val editor = host.service()?.currentInputEditorInfo ?: return@runCatching null
                    if (host.secure() || !letterShortcutsAllowed(editor.inputType, editor.imeOptions)) null
                    else host.swipeLayout()
                }.getOrNull()
            } else null
            if (layout != null) state.swipePainter.useFont(textFace(view.context))
            if (layout != null && prefs.shortcuts.mode != SwipeHint.HIDDEN) {
                drawSwipeHints(view, state, canvas, prefs.shortcuts, layout)
            } else state.paste.stop()
            drawPress(view, state, canvas)
            if (pane?.menuVisible == true && bitmap != null) {
                pane.drawMenu(canvas, bitmap, state.tip, surfaceRadius(view, state.tip.width(), state.tip.height()), state.surface)
            }
            if (layout != null) drawSwipePrompt(view, state, canvas)
            DoubaoDeleteUndo.prompt(view)?.let { drawUndo(view, state, canvas, it) }
            return result
        } finally {
            if (save >= 0) canvas.restoreToCount(save)
        }
    }

    // Draw after the native bitmap. The prompt never becomes part of the
    // cached keyboard, and it can disappear even without a native repaint.
    private fun drawSwipeHints(view: View, state: RenderState, canvas: Canvas, config: SwipeShortcuts, layout: SwipeLayout) {
        val bindings = config.bindingsFor(layout)
        var watching = false
        var hasText: Boolean? = null
        val dark = WeTypeSettings.isHostDarkMode(view.resources)
        val editor = actions?.service()?.currentInputEditorInfo?.let(SwipeEditor::forEditor)
        val chinese = view.resources.configuration.locales[0].language == "zh"
        for (key in state.keys.visibleFaces) {
            val id = layout.keyFor(key.swipeLabel ?: continue) ?: continue
            val assigned = bindings[id] ?: continue
            val binding = editor?.hint(config, assigned) ?: assigned
            val color = if (key.lightInk) 0xaaffffff.toInt() else 0x99000000.toInt()
            val room = key.visualBottom - key.labelBottom
            val width = swipeHintWidth(key.width.toFloat(), key.visualHeight.toFloat(), layout.grid) *
                if (state.pane?.narrow == true) .76f else 1f
            val accent = config.accent(binding.action, dark)?.takeIf {
                if (effectiveSwipeHint(config.mode, room, width) != SwipeHint.LINE) false
                else if (binding.action == SwipeAction.PASTE) {
                    watching = true
                    state.paste.observe(view)
                } else if (editor?.known == true && (binding.action.wholeField ||
                        (binding.action == SwipeAction.SELECT_ALL && !editor.selected))) {
                    editor.active(binding.action) || (hasText ?: (actions?.hasText() == true).also { hasText = it })
                } else editor?.active(binding.action) == true
            }
            if (state.pane != null || !state.tip.intersects(key.left.toFloat(), key.top.toFloat(),
                    key.right.toFloat(), key.bottom.toFloat())) {
                state.swipePainter.mark(canvas, binding, config.mode, chinese, state.x(key.cx),
                    key.visualBottom.toFloat(), width, room, color, accent)
            }
        }
        if (!watching) state.paste.stop()
    }

    private fun drawSwipePrompt(view: View, state: RenderState, canvas: Canvas) {
        val swipe = state.letterSwipe
        val binding = swipe.prompt ?: return
        val key = swipe.activeKey?.takeIf { it.visible } ?: return
        val style = DoubaoSurfaceStyle(view)
        state.swipePainter.prompt(canvas, binding, view.resources.configuration.locales[0].language == "zh",
            state.x(key.cx), key.visualBottom.toFloat(), key.visualHeight.toFloat(), view.width.toFloat(), view.height.toFloat(),
            key.radius, style.bubble or Color.BLACK, tint(view, "theme_color") or Color.BLACK,
            if (key.lightInk || swipe.selected) Color.WHITE else Color.BLACK, swipe.selected)
    }

    private fun drawUndo(view: View, state: RenderState, canvas: Canvas, swipe: DeleteSwipe) {
        val key = swipe.key
        val density = view.resources.displayMetrics.density
        val placement = undoHintPlacement(key, state.keys, view.height, density) ?: return
        val right = state.x(key.right.toFloat()).coerceAtMost(view.width.toFloat())
        if (right <= 0f) return
        val style = DoubaoSurfaceStyle(view)
        drawUndoHint(
            canvas, state.overlay, state.surface, right, placement.top, placement.height,
            doubaoKeyRadius(style.keyCorner, view.width, right, placement.height),
            view.resources.configuration.locales[0].language == "zh", swipe.selected,
            style.bubble, tint(view, "theme_color") or Color.BLACK,
            if (swipe.selected || WeTypeSettings.isHostDarkMode(view.resources)) Color.WHITE else Color.BLACK
        )
    }

    private fun drawShortcuts(view: View, state: RenderState, canvas: Canvas, bitmap: Bitmap?) {
        val assets = fonts ?: return
        if (state.slots.isEmpty()) return
        for (slot in state.slots) {
            if (!slot.visible) continue
            val key = slot.original
            canvas.drawRect(state.x(key.left.toFloat()), key.visualTop.toFloat(), state.x(key.right.toFloat()),
                key.visualBottom.toFloat(), state.clear)
        }
        val dark = WeTypeSettings.isHostDarkMode(view.resources)
        val normal = tint(view, if (dark) DARK_KEY_COLOR_GROUP_ID else LIGHT_KEY_COLOR_GROUP_ID)
        for (slot in state.slots) {
            if (!slot.visible) continue
            val box = RectF(state.x(slot.x.toFloat()), slot.y.toFloat(), state.x(slot.right.toFloat()), slot.bottom.toFloat())
            val radius = keyRadius(view, box.width(), box.height())
            if ((slot.action == KeyCommand.ENTER || slot.action == KeyCommand.NATIVE) && bitmap != null) {
                // Reuse the native punctuation, space/voice and enter artwork
                // at 1:1 scale. Crop the centre so the icons never stretch.
                val x = (slot.original.cx - slot.width * .5f).roundToInt()
                val y = (slot.original.cy - slot.height * .5f).roundToInt()
                val source = Rect(x, y, x + slot.width, y + slot.height)
                val pane = state.pane
                if (pane != null && slot.width == slot.original.width) {
                    val save = canvas.save()
                    try {
                        canvas.translate(box.left, box.top)
                        state.surface.clipAtOrigin(canvas, box.width(), box.height(), radius)
                        canvas.translate(-box.left, -source.top.toFloat())
                        pane.draw(canvas, bitmap, source.left, source.top, source.right, source.bottom, state.surface, radius)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                    continue
                }
                if (slot.width == slot.original.width && slot.height == slot.original.visualHeight) {
                    canvas.drawBitmap(bitmap, source, box, null)
                    continue
                }
                val save = canvas.save()
                try {
                    canvas.translate(box.left, box.top)
                    box.offsetTo(0f, 0f)
                    state.surface.clipAtOrigin(canvas, box.width(), box.height(), radius)
                    canvas.drawBitmap(bitmap, source, box, null)
                } finally {
                    canvas.restoreToCount(save)
                }
                continue
            }
            val back = slot.action == KeyCommand.BACK
            val color = if (back || dark) Color.WHITE else Color.BLACK
            state.paint.blendMode = BlendMode.SRC_OVER
            state.paint.color = if (back) tint(view, "theme_color") else normal
            with(state.surface) {
                target = canvas
                backgroundPaint = state.paint
                colorOsDarkMode = if (back) null else WeTypeWindowHooks.colorOsKeyMaterialDarkMode
                try {
                    drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, state.paint)
                    drawPendingContour()
                } finally {
                    clearPendingContour()
                    target = null
                }
            }
            val h = minOf(box.height(), view.width * .13f)
            when (slot.action) {
                KeyCommand.BACK, KeyCommand.EMOJI -> SfSymbols.drawSymbol(canvas, assets,
                    if (back) "arrow.left" else "face.smiling", box, h * .40f, color, fitFraction = .78f)
                else -> {
                    box.inset(box.width() * .08f, 0f)
                    val label = when {
                        slot.action != KeyCommand.SYMBOLS -> "123"
                        state.page == DoubaoBoard.ALPHABET -> "#+="
                        else -> "符号"
                    }
                    val size = if (label == "123" && slot.width >= h * 1.12f) .40f else .355f
                    SfSymbols.drawText(canvas, assets, label, box, h * size, color, typeface = keyFace(view))
                }
            }
        }
    }

    private fun drawPress(view: View, state: RenderState, canvas: Canvas) {
        fun highlight(key: DoubaoKeyFaces.Face, slot: KeySlot?, color: Int) {
            val overlay = state.overlay
            overlay.color = color
            val radius = if (slot == null) key.radius else keyRadius(view, slot.width.toFloat(), slot.height.toFloat())
            with(state.surface) {
                target = canvas
                try {
                    drawRoundRect(state.x((slot?.x ?: key.left).toFloat()), (slot?.y ?: key.visualTop).toFloat(),
                        state.x((slot?.right ?: key.right).toFloat()), (slot?.bottom ?: key.visualBottom).toFloat(),
                        radius, radius, overlay)
                } finally {
                    target = null
                }
            }
        }
        val animate = state.keys.draw(SystemClock.uptimeMillis()) { key, color ->
            val native = state.slots.firstOrNull { it.original === key &&
                (it.action == KeyCommand.ENTER || it.action == KeyCommand.COMBINED || it.action == KeyCommand.NATIVE) }
            highlight(key, native, color)
        }
        state.letterSwipe.activeKey?.takeIf { it.visible }?.let {
            highlight(it, null, if (it.lightInk) 0x4effffff else 0x3f000000)
        }
        DoubaoDeleteUndo.slidingKey(view)?.let {
            highlight(it, null, if (it.lightInk) 0x4effffff else 0x3f000000)
        }
        state.shortcuts.highlight?.let {
            highlight(it.original, it, if (it.original.lightInk) 0x4effffff else 0x3f000000)
        }
        if (animate) view.postInvalidateOnAnimation()
    }

    private fun isRail(p: MethodHookParam, v: View) = isDoubaoSymbolRail(
        p[0] as Int, p[1] as Int, p[2] as Int, p[3] as Int, v.width, v.height
    )

    // The native filter list clips pressed and scrolled items separately from its fill.
    private fun clipRail(p: MethodHookParam) {
        val v = p.thisObject as? View ?: return
        if (!isRail(p, v)) return
        val height = (p[3] as Int) - (p[1] as Int)
        val floating = states[v]?.floating ?: DoubaoViews.inFloatingKeyboard(v)
        val inset = if (floating) doubaoFloatingInset(v.width, v.height, height, DoubaoFloatingLayout.reduction(v)) else 0
        if (inset > 0) {
            p[1] = (p[1] as Int) + inset
            p[3] = (p[3] as Int) - inset
        }
        val radius = keyRadius(v, ((p[2] as Int) - (p[0] as Int)).toFloat(), (height - 2 * inset).toFloat(), rail = true)
        for (i in 4..7) p[i] = radius
    }

    private fun surfaceRadius(v: View, width: Float, height: Float) =
        doubaoKeyRadius(WeTypeSettings.getKeyCornerRadiusXposed(v.resources), v.width, width, height)

    private fun keyRadius(v: View, width: Float, height: Float, rail: Boolean = false): Float {
        val radius = surfaceRadius(v, width, height)
        val landscape = v.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!doubaoWideKeyboard(v.width, v.height, landscape) || windowField?.get(v) != "soft_view") return radius
        val railHeight = if (rail) height else states[v]?.rail?.height()?.toFloat() ?: 0f
        // The native scale is relative to the 3x skin. Layout margins,
        // unlike the font sizes, are expressed in unscaled design units.
        val scale = if (railHeight > 0f && height > railHeight / 2f) {
            softScaleField?.getDouble(v)?.toFloat()?.times(3f) ?: v.resources.displayMetrics.density
        } else 0f
        return doubaoLandscapeRadius(radius, v.width, width, height, railHeight, scale)
    }

    private fun isKey(p: MethodHookParam): Boolean {
        val v = p.thisObject as? View ?: return false
        val density = v.resources.displayMetrics.density
        val w = (p[2] as Int) - (p[0] as Int)
        val h = (p[3] as Int) - (p[1] as Int)
        return (w >= 9f * density && h >= 14f * density && w < v.width * .93f &&
            h < v.height * .58f && (h <= 116f * density || isDoubaoTallAction(
                p[0] as Int, p[1] as Int, p[2] as Int, p[3] as Int, v.width, v.height))) || isRail(p, v)
    }

    private fun tint(view: View, name: String) = WeTypeSettings.getAppearanceColorXposed(name, view.resources)

    private fun fill(p: MethodHookParam) {
        val v = p.thisObject as? View ?: return
        val role = palette.role(p[4] as Int) ?: return
        if (role == FillRole.BACKGROUND) {
            if ((p[2] as Int) - (p[0] as Int) >= v.width * .8f) {
                p[4] = Color.TRANSPARENT
                if (p.argumentCount == 11) p[5] = Color.TRANSPARENT
            }
            return
        }
        if (!isKey(p)) return
        if (role == FillRole.SHADOW || role == FillRole.BORDER) {
            p.result = null
            return
        }
        val gradient = p.argumentCount == 11
        if (gradient && palette.role(p[5] as Int) != role) return
        val originalRadius = p[if (gradient) 7 else 5] as Float
        val rail = isRail(p, v)
        if (originalRadius <= 0f && role != FillRole.BRAND && !rail) return
        when (role) {
            FillRole.KEY_LIGHT -> WeTypeThemeMode.observe(false)
            FillRole.KEY_DARK -> WeTypeThemeMode.observe(true)
            FillRole.KEY_TRANSLUCENT -> Unit
            else -> Unit
        }
        val colorId = when {
            role == FillRole.BRAND -> "theme_color"
            WeTypeSettings.isHostDarkMode(v.resources) -> DARK_KEY_COLOR_GROUP_ID
            else -> LIGHT_KEY_COLOR_GROUP_ID
        }
        val color = tint(v, colorId)
        val left = (p[0] as Int).toFloat()
        val rawTop = p[1] as Int
        val right = (p[2] as Int).toFloat()
        val rawBottom = p[3] as Int
        val state = states.getOrPut(v) { RenderState(DoubaoViews.inFloatingKeyboard(v)) }
        val inset = if (state.floating) doubaoFloatingInset(v.width, v.height, rawBottom - rawTop, DoubaoFloatingLayout.reduction(v)) else 0
        val top = (rawTop + inset).toFloat()
        val bottom = (rawBottom - inset).toFloat()
        val w = right - left
        // Unlike a letter popup, a long-press grid menu arrives as a wide
        // key fill followed by a small selection fill. Neither is a key.
        val pane = state.pane
        val menu = pane != null && !rail && role != FillRole.BRAND && state.tip.isEmpty &&
            !state.rail.isEmpty && top < state.rail.bottom && w > state.rail.width() * 1.28f &&
            bottom - top > state.rail.height() * .21f &&
            bottom - top < state.rail.height() * .62f
        val radius = if (menu) surfaceRadius(v, w, bottom - top) else keyRadius(v, w, bottom - top, rail)
        if (menu && pane != null) {
            val bitmap = bitmapField?.get(v) as? Bitmap
            if (bitmap != null && !bitmap.isRecycled) {
                state.tip.set(left, top, right, bottom)
                pane.beforeMenu(bitmap, state.tip)
            }
        }
        // The rail shares the key material, but it scrolls. The host highlights
        // each individual symbol. Never record the whole list as a single key.
        if (rail) {
            state.rail.set(p[0] as Int, rawTop + inset, p[2] as Int, rawBottom - inset)
            val mode = WeTypeSettings.readProfilesXposed().wideNine
            state.narrowRail = mode == WideNineMode.SPLIT && DoubaoWideNine.target(v, mode) != null
        } else if (!state.tip.contains((left + right) * .5f, (top + bottom) * .5f)) {
            state.keys.record(p[0] as Int, p[1] as Int, p[2] as Int, p[3] as Int,
                radius, color, WeTypeSettings.isHostDarkMode(v.resources), inset)
        }
        val canvas = canvasField?.get(v) as? Canvas
        if (canvas == null || gradient) {
            if (inset > 0) {
                p[1] = rawTop + inset
                p[3] = rawBottom - inset
            }
            p[4] = color
            if (gradient) p[5] = color
            val first = if (gradient) 7 else 5
            for (i in first until if (gradient) 11 else p.argumentCount - 1) p[i] = radius
            return
        }
        val paint = state.paint
        paint.color = if (menu)
            DoubaoSurfaceStyle(v).bubble or Color.BLACK else color
        paint.blendMode = if (p[p.argumentCount - 1] == true) BlendMode.SRC else BlendMode.SRC_OVER
        with(state.surface) {
            target = canvas
            backgroundPaint = paint
            colorOsDarkMode = WeTypeWindowHooks.colorOsKeyMaterialDarkMode?.takeUnless { role == FillRole.BRAND }
            try {
                drawRoundRect(left, top, right, bottom, radius, radius, paint)
                p.result = null
                drawPendingContour()
            } finally {
                clearPendingContour()
                target = null
            }
        }
    }

    // 1.5.11 passes two corner radii, then the popup and its attached key.
    // Only draw the menu. The keyboard already owns the cap and pressed overlay.
    private fun drawTip(p: MethodHookParam) {
        val view = p.thisObject as? View ?: return
        val canvas = canvasField?.get(view) as? Canvas ?: return
        val left = p[2] as Float
        val top = p[3] as Float
        val right = p[4] as Float
        val bottom = p[5] as Float
        if (right <= left || bottom <= top) return
        if (p.method.name == "drawTouchTipBubbleShadow") {
            p.result = null
            return
        }
        val state = states.getOrPut(view) { RenderState(DoubaoViews.inFloatingKeyboard(view)) }
        state.tip.set(left, top, right, bottom)
        state.pane?.let { pane ->
            val bitmap = bitmapField?.get(view) as? Bitmap
            if (bitmap != null && !bitmap.isRecycled) pane.beforeMenu(bitmap, state.tip)
        }
        // The one-character swipe bubble is narrower than a two-option
        // long-press menu. Preserve the host's menu geometry and hit targets.
        val compact = state.compactTip
        compact.setEmpty()
        val side = swipeSymbolSide(right - left, bottom - top, view.width.toFloat())
        if (side > 0f && runCatching { actions?.swipeLayout()?.grid == false }.getOrDefault(false)) {
            val x = state.tip.centerX()
            compact.set(x - side / 2, bottom - side, x + side / 2, bottom)
        }
        val plate = if (compact.isEmpty) state.tip else compact
        val radius = surfaceRadius(view, plate.width(), plate.height())
        val paint = state.paint
        paint.blendMode = BlendMode.SRC_OVER
        // Opaque so the letter row underneath cannot show through.
        paint.color = DoubaoSurfaceStyle(view).bubble or Color.BLACK
        with(state.surface) {
            target = canvas
            colorOsDarkMode = null
            try {
                drawRoundRect(plate.left, plate.top, plate.right, plate.bottom, radius, radius, paint)
                p.result = null
            } finally {
                target = null
            }
        }
    }

    fun textFace(context: Context): Typeface? =
        KeyboardFonts.resolve(context, WeTypeSettings.readProfilesXposed().keyFont)
            ?: fonts?.let { SfSymbols.getTypeface(it) }

    private fun keyFace(view: View) =
        KeyboardFonts.resolve(view.context, WeTypeSettings.readProfilesXposed().keyFont)

    private fun font(p: MethodHookParam) {
        keyFace(p.thisObject as View)?.let {
            p[1] = it
            return
        }
        val assets = fonts ?: return
        val weight = (p[1] as? Typeface)?.weight ?: 400
        SfSymbols.getTypeface(assets, weight)?.let { p[1] = it }
    }

    private fun rememberCaption(view: View, bounds: Rect, text: String, color: Int) {
        val state = states[view] ?: return
        if (state.tip.contains(bounds.exactCenterX(), bounds.exactCenterY())) return
        val key = state.keys.at(bounds.exactCenterX(), bounds.exactCenterY()) ?: return
        // The fold stroke uses a native font icon and bypasses the text path.
        if (text == "\ue37d") {
            key.swipeLabel = text
            key.labelBottom = key.cy + key.visualHeight * .18f
        }
        val caption = keyCaption(text)
        if (caption != KeyCaption.OTHER) key.caption = caption
        // action_button_text_disable in all three stock skins is 30% alpha.
        if (isTrailingAction(key, view.width, view.height) && text.isNotBlank()) {
            key.dimArrow = Color.alpha(color) in 76..77
        }
    }

    private fun gradientLabel(p: MethodHookParam) {
        val text = p[0] as? String ?: return
        rememberCaption(p.thisObject as View, p[10] as Rect, text, p[4] as Int)
        val useFont = doubaoAppearance(text) == WeTypeKeyAppearance.FontOnly
        if (useFont) font(p)
        fitRailText(p, p[10] as Rect, text)
        if (useFont) alignLabel(p, text, 10)
    }

    private fun fitRailText(p: MethodHookParam, rect: Rect, text: String) {
        val state = states[p.thisObject as? View ?: return] ?: return
        if (!state.narrowRail || !state.rail.contains(rect.centerX(), rect.centerY()) ||
            state.tip.contains(rect.exactCenterX(), rect.exactCenterY()) || text.none { it.isLetterOrDigit() }) return
        val field = if (p[p.argumentCount - 1] == true) softScaleField else scaleField
        val scale = field?.getDouble(p.thisObject)?.toFloat() ?: return
        if (scale <= 0f || !scale.isFinite()) return
        val size = p[2] as Int
        val paint = state.glyphPaint
        paint.typeface = p[1] as? Typeface
        paint.textSize = size * scale
        paint.letterSpacing = p[p.argumentCount - 3] as Float
        val width = paint.measureText(text)
        if (width > 0f) p[2] = (size * minOf(.70f, .39f * state.rail.width() / width)).roundToInt().coerceAtLeast(1)
    }

    // Mirror KeyboardView's single-line Paint setup, then translate a copy
    // of the label rectangle. The host still paints the actual text, including
    // its gradient, opacity, spacing and pressed state.
    private fun alignLabel(p: MethodHookParam, text: String, rectIndex: Int) {
        val view = p.thisObject as? View ?: return
        val state = states[view] ?: return
        val rect = p[rectIndex] as? Rect ?: return
        val gravity = p[3] as Int
        if (rect.isEmpty || gravity and 32 == 0) return
        val field = if (p[rectIndex + 1] == true) softScaleField else scaleField
        val scale = field?.getDouble(view)?.toFloat() ?: return
        if (!scale.isFinite() || scale <= 0f) return
        val size = p[2] as Int
        if (state.tip.contains(rect.exactCenterX(), rect.exactCenterY())) {
            if (gravity and 4 == 0 || size <= 0 || '\n' in text) return
            val paint = state.glyphPaint
            paint.typeface = p[1] as? Typeface
            paint.textSize = size * scale
            paint.letterSpacing = p[rectIndex - 1] as Float
            val ink = state.ink
            val bubble = state.compactTip
            if (!bubble.isEmpty && text.length == 1 && !text[0].isLetter() && rectIndex == 8) {
                val canvas = canvasField?.get(view) as? Canvas ?: return
                paint.textSize = minOf(paint.textSize, bubble.height() * .61f)
                paint.getTextBounds(text, 0, 1, ink)
                if (!ink.isEmpty) {
                    paint.color = p[4] as Int
                    canvas.drawText(text, bubble.centerX() - ink.exactCenterX(),
                        bubble.centerY() - ink.exactCenterY(), paint)
                    p.result = null
                    return
                }
            }
            paint.getTextBounds(text, 0, text.length, ink)
            paint.getFontMetricsInt(state.metrics)
            val dy = doubaoTipOffset(rect.height(), state.metrics.top, state.metrics.bottom, ink.top, ink.bottom)
            if (dy != 0) p[rectIndex] = Rect(rect).apply { offset(0, dy) }
            return
        }
        val key = state.keys.at(rect.exactCenterX(), rect.exactCenterY())
        // The native T9 corner digit has its own slot, outside the centered
        // caption. Keep its top padding after moving the visible upper edge.
        if (key != null && key.insetY > 0 && text.length == 1 && text[0] in '1'..'9' &&
            key.width > key.height && rect.width() < key.width * .4f &&
            rect.exactCenterX() > key.cx + key.width * .2f &&
            rect.exactCenterY() < key.cy - key.height * .2f) {
            p[rectIndex] = Rect(rect).apply { offset(0, key.insetY) }
            return
        }
        val rail = state.rail
        if (key == null && (rail.isEmpty || !isDoubaoRailMark(text,
                rect.width().toFloat() / rail.width(), rect.height().toFloat() / rail.height(),
                (rect.exactCenterX() - rail.exactCenterX()) / rail.width(),
                (rect.exactCenterY() - rail.top) / rail.height()))) return
        val cx = key?.cx ?: rail.exactCenterX()
        val cy = key?.cy ?: doubaoRailCenter(rect.top, rect.bottom, rail.top, rail.bottom)
        val w = (key?.width ?: rail.width()).toFloat()
        val h = (key?.height ?: rect.height()).toFloat()
        val kind = if (key == null) DoubaoLabel.SYMBOL else doubaoLabel(
            text, rect.width() / w, rect.height() / h,
            (rect.exactCenterX() - cx) / w, (rect.exactCenterY() - cy) / h,
            size * scale / h) ?: return
        val paint = state.glyphPaint
        paint.typeface = p[1] as? Typeface
        paint.textSize = size * scale
        paint.letterSpacing = p[rectIndex - 1] as Float
        val ink = state.ink
        paint.getTextBounds(text, 0, text.length, ink)
        if (ink.isEmpty) return
        // Classify native label slots with the original geometry, then size
        // and position the letter and its hint within the visible cap.
        val visualHeight = key?.visualHeight ?: h.toInt()
        val adjusted = doubaoLabelSize(kind, size, scale, w.toInt(), visualHeight, ink.width(), ink.height()).let {
            if (key == null && state.narrowRail) (it * .70f).roundToInt().coerceAtLeast(1) else it
        }
        if (adjusted != size) {
            paint.textSize = adjusted * scale
            paint.getTextBounds(text, 0, text.length, ink)
            if (ink.isEmpty) return
        }
        val dx = doubaoPunctuationOffset(ink.exactCenterX(), paint.measureText(text),
            rect.centerX().toFloat(), cx)
        if (!dx.isFinite() || kotlin.math.abs(dx) > w * .5f) return
        if (kind == DoubaoLabel.HINT && key != null) key.hasSwipeHint = true
        if (key != null && (kind == DoubaoLabel.LETTER || kind == DoubaoLabel.LOWER)) {
            key.swipeLabel = text
            // Use the cap line across the row. The tail of a lowercase g or y
            // needs a little more room than a capital.
            key.labelBottom = cy + doubaoLineCenter(kind, text, visualHeight.toFloat(), w,
                (rect.exactCenterY() - cy) * (visualHeight / h), view.width.toFloat(), key.hasSwipeHint) +
                paint.textSize * if (kind == DoubaoLabel.LOWER) .47f else .37f
        }
        if (key != null && kind in gridLabels) {
            key.swipeLabel = text
            key.labelBottom = cy + ink.height() * .5f
        }
        val dy = if (gravity and 4 == 0) 0 else {
            val offset = doubaoLineCenter(kind, text, visualHeight.toFloat(), w,
                (rect.exactCenterY() - cy) * (visualHeight / h), view.width.toFloat(),
                hasSwipeHint = key?.hasSwipeHint == true)
            // Use the same cap or x-height reference as a single-line key.
            // Descenders (Q, g, y) must not move the rest of the row.
            when (kind) {
                DoubaoLabel.LETTER -> paint.getTextBounds("H", 0, 1, ink)
                DoubaoLabel.LOWER -> paint.getTextBounds("x", 0, 1, ink)
                else -> Unit
            }
            val center = ink.exactCenterY()
            paint.getFontMetricsInt(state.metrics)
            val baseline = rect.centerY() - (state.metrics.top + state.metrics.bottom) / 2
            (cy + offset - baseline - center).roundToInt()
        }
        if (kotlin.math.abs(dy) > h * .38f) return
        if (adjusted != size) p[2] = adjusted
        if (gravity and 3 != 1) p[3] = (gravity and 2.inv()) or 1
        if (dx.roundToInt() != 0 || dy != 0) p[rectIndex] = Rect(rect).apply { offset(dx.roundToInt(), dy) }
    }

    private fun label(p: MethodHookParam) {
        val view = p.thisObject as? View ?: return
        val text = p[0] as? String ?: return
        val bounds = p[8] as? Rect ?: return
        if (bounds.isEmpty) return
        val original = p[4] as Int
        rememberCaption(view, bounds, text, original)
        val appearance = doubaoAppearance(text)
        if (appearance == WeTypeKeyAppearance.FontOnly) font(p)
        fitRailText(p, bounds, text)
        if (palette.role(original) == FillRole.BRAND) p[4] = tint(view, "theme_color")
        if (appearance == null) return
        if (appearance == WeTypeKeyAppearance.FontOnly) {
            alignLabel(p, text, 8)
            return
        }
        val assets = fonts ?: return
        val canvas = canvasField?.get(view) as? Canvas ?: return
        val state = states[view]
        val keys = state?.keys?.takeUnless { state.tip.contains(bounds.exactCenterX(), bounds.exactCenterY()) }
        val key = keys?.at(bounds.exactCenterX(), bounds.exactCenterY())?.takeIf {
            bounds.width().toFloat() in (it.width * .55f)..(it.width * 1.55f) &&
                bounds.height().toFloat() in (it.height * .5f)..(it.height * 1.45f)
        }
        val rect = if (key == null) RectF(bounds) else RectF(
            key.left.toFloat(), key.visualTop.toFloat(), key.right.toFloat(), key.visualBottom.toFloat())
        // The height slider stretches the key well beyond its normal aspect
        // ratio. Bound action sizes by the width of the keyboard as well.
        val nominal = if (key == null) rect.height() else keys.referenceHeight(key, view.height)
        val rowHeight = if (view.width > 0) minOf(nominal, view.width * .13f) else nominal
        val color = p[4] as Int
        val drawn = when (appearance) {
            is WeTypeKeyAppearance.Symbol -> {
                val reference = when (appearance.name) {
                    "shift", "shift.fill", "capslock.fill" -> 22f
                    "delete.left" -> 20f
                    else -> 19f
                }
                SfSymbols.drawSymbol(canvas, assets, appearance.name, rect,
                    rowHeight * reference / 43f * .85f, color, weight = 400, fitFraction = .82f)
            }
            is WeTypeKeyAppearance.Text -> {
                rect.inset(rect.width() * .10f, 0f)
                SfSymbols.drawText(canvas, assets, appearance.value, rect, rowHeight * .355f, color,
                    typeface = keyFace(view))
            }
            WeTypeKeyAppearance.Empty -> true
            WeTypeKeyAppearance.FontOnly -> false
        }
        if (drawn) p.result = null
    }

    fun redraw(view: View) {
        if (view.width > 0 && view.height > 0) {
            runCatching { invalidateRect?.invoke(view, Rect(0, 0, view.width, view.height)) }
            view.invalidate()
        }
    }

    fun release() {
        DoubaoDeleteUndo.clear()
        actions = null
        SwipeEditor.reset()
        states.values.forEach { it.dispose() }
        states.clear()
        fonts = null
    }
}
