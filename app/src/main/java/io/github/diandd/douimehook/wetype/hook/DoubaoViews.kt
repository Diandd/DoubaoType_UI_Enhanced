package io.github.diandd.douimehook.wetype.hook

import android.content.res.ColorStateList
import io.github.diandd.douimehook.wetype.graphics.CandidateAppearance
import android.graphics.Rect
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import io.github.diandd.douimehook.wetype.settings.CANDIDATE_COLOR_GROUP_ID
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.*
import java.lang.reflect.Field
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object DoubaoViews {
    private const val PACKAGE = "com.bytedance.android.doubaoime"
    private const val ROOT = "com.bytedance.android.input.keyboard.areacontrol.InputViewRoot"
    private const val BAR = "com.bytedance.common_biz.tool_bar.view."
    private const val ITEM = BAR + "widgets.CandidateItemView"
    private const val PINYIN_ITEM = BAR + "widgets.CandidateItemPinyinView"
    private const val PHRASE_ITEM = BAR + "widgets.CandidateItemCommonPhraseView"
    private const val LIST = BAR + "views.CandidateListView"
    private const val IDLE = BAR + "views.CandidateIdleView"
    private class Toolbox(val refresh: String, val mode: Field, val config: Field, val style: Field) {
        fun isDefault(view: View): Boolean = runCatching {
            mode.getInt(view) != 1 && (style.get(config.get(view)) as? Enum<*>)?.name == "DEFAULT"
        }.getOrDefault(false)
    }
    private var toolbox: Toolbox? = null

    // CandidateIdleView moved its logo state and refresh method together.
    // Check the concrete style type once. A missing mode must never allow an avatar override.
    private fun resolveToolbox(type: Class<*>): Toolbox? {
        for ((modeName, configName, refresh) in listOf(Triple("l", "m", "z"), Triple("k", "l", "x"))) {
            val match = runCatching {
                val mode = type.getDeclaredField(modeName)
                if (mode.type != Integer.TYPE) return@runCatching null
                val config = type.getDeclaredField(configName)
                val style = config.type.declaredFields.singleOrNull {
                    it.type.name == BAR + "config.ToolboxStyle" && it.type.isEnum
                } ?: return@runCatching null
                mode.isAccessible = true
                config.isAccessible = true
                style.isAccessible = true
                Toolbox(refresh, mode, config, style)
            }.getOrNull()
            if (match != null) return match
        }
        return null
    }

    private val ids = hashMapOf<String, Int>()
    fun id(view: View, name: String) =
        ids.getOrPut(name) { view.resources.getIdentifier(name, "id", PACKAGE) }
    private fun View.child(name: String): View? {
        val id = id(this, name)
        return if (id == 0) null else findViewById(id)
    }

    fun find(root: View, name: String): View? = root.child(name)

    private class CandidateStyle(val original: Drawable?) {
        val surface = GradientDrawable()
    }
    private data class TextStyle(val original: ColorStateList, val applied: ColorStateList)
    private data class Logo(
        val original: Drawable?, val tint: ColorStateList?, val background: Drawable?, val padding: Rect
    )
    private val candidates = WeakHashMap<View, CandidateStyle>()
    private val candidateLabels = WeakHashMap<TextView, TextStyle>()
    private val highlights = WeakHashMap<TextView, ColorStateList>()
    private val ZERO_PADDING = Rect()
    private val logos = WeakHashMap<ImageView, Logo>()
    private val padding = WeakHashMap<View, Int>()
    private data class Backdrop(val alpha: Float, val background: Drawable?)
    private val backdrops = WeakHashMap<View, Backdrop>()
    private val roots = WeakHashMap<ViewGroup, Boolean>()
    private class FloatingOutline(
        val rect: Rect, val radius: Float, val previous: ViewOutlineProvider?
    ) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(rect, radius)
        }
    }
    private val frames = WeakHashMap<ViewGroup, FloatingOutline>()
    private var render: ((ViewGroup, Rect, Float) -> Unit)? = null
    private var remove: ((ViewGroup) -> Unit)? = null

    fun setFloatingRenderer(apply: (ViewGroup, Rect, Float) -> Unit, clear: (ViewGroup) -> Unit) {
        render = apply
        remove = clear
    }
    fun isFloating(view: View) = view is ViewGroup && roots[view] == true
    fun inFloatingKeyboard(keyboard: View): Boolean {
        var parent = keyboard.parent
        while (parent is ViewGroup) {
            roots[parent]?.let { return it }
            parent = parent.parent
        }
        return false
    }

    private fun clearFrame(root: ViewGroup) {
        val frame = frames.remove(root) ?: return
        // On docking, Doubao may already have replaced its own outline.
        if (root.outlineProvider === frame) root.outlineProvider = frame.previous
        remove?.invoke(root)
    }

    fun clearFloating() = frames.keys.toList().forEach(::clearFrame)

    fun install() {
        val type = loadClassOrNull(ROOT)
        DoubaoFloatingLayout.install(type)
        DoubaoWideNine.install(type)
        type?.declaredMethods?.forEach { m ->
            when (m.name) {
                "onAttachedToWindow", "setInputViewImageBg", "onConfigurationChanged" -> m.hookAfter { p ->
                    val root = p.thisObject as ViewGroup
                    if (m.name == "onConfigurationChanged") {
                        WeTypeThemeMode.reset(root.resources.configuration)
                    }
                    bind(root)
                    if (m.name == "onAttachedToWindow") HookEnvironment.postTracked(root) { reconcile(listOf(root)) }
                }
                // 1.5.11 repaints the two spacer backgrounds after a skin change.
                "h" -> if (m.parameterCount == 0 && m.returnType == Void.TYPE) m.hookAfter { p ->
                    bind(p.thisObject as ViewGroup)
                }
                "setFloatingInputMode" -> if (m.parameterTypes.sameAs(java.lang.Boolean.TYPE)) m.hookAfter { p ->
                    val root = p.thisObject as ViewGroup
                    val floating = p[0] == true
                    roots[root] = floating
                    if (!floating) clearFrame(root)
                    bind(root)
                    HookEnvironment.postTracked(root) {
                        if (root.isAttachedToWindow) {
                            // A size-preserving switch may reuse the old display list.
                            reconcile(listOf(root))
                            root.rootView.requestLayout()
                        }
                    }
                }
                "onDetachedFromWindow" -> m.hookBefore { p ->
                    val root = p.thisObject as ViewGroup
                    DoubaoPanels.unbind(root)
                    roots.remove(root)
                    clearFrame(root)
                }
            }
        }
        DoubaoCandidateFonts.install()
        // All three setters use 1 for the first candidate, 2 for pin mode.
        // Pinyin items rebuild their TextViews *after* applying the item state.
        for ((name, setter) in listOf(ITEM to "b", PINYIN_ITEM to "a", PHRASE_ITEM to "a")) {
            val methods = loadClassOrNull(name)?.declaredMethods ?: continue
            methods.firstOrNull {
                it.name == setter && it.parameterTypes.sameAs(Integer.TYPE) && it.returnType == Void.TYPE
            }?.hookAfter { p -> candidate(p.thisObject as View, p[0] == 1) }
            if (name == PINYIN_ITEM) methods.firstOrNull {
                it.name == "setSegments" && it.parameterTypes.sameAs(List::class.java)
            }?.hookAfter { p -> refreshCandidate(p.thisObject as View) }
            // The host can set its font again after both the item state and setSegments.
            methods.firstOrNull {
                it.returnType == Void.TYPE && when (name) {
                    PINYIN_ITEM -> it.parameterTypes.sameAs(TextView::class.java, Typeface::class.java)
                    ITEM -> it.name == "c" && it.parameterCount == 0
                    else -> it.name == "b" && it.parameterCount == 0
                }
            }?.hookAfter { p ->
                val item = p.thisObject as View
                val text = when (item) {
                    is TextView -> item
                    is ViewGroup -> if (name == PINYIN_ITEM) p[0] else item.getChildAt(0)
                    else -> null
                }
                if (text is TextView) DoubaoCandidateFonts.apply(text)
            }
        }
        loadClassOrNull(IDLE)?.let { type ->
            val binding = resolveToolbox(type) ?: return@let
            toolbox = binding
            type.declaredMethods.filter {
                it.name == "onLayout" ||
                    (it.name == binding.refresh && it.parameterCount == 0 && it.returnType == Void.TYPE)
            }.forEach { method ->
                method.hookAfter { p -> toolbar(p.thisObject as View) }
            }
        }
        loadClassOrNull(LIST)?.declaredMethods?.let { methods ->
            // Pair suggestions and emoji captions receive their font in the
            // list's item factory, after the label has been populated.
            val arrow = BAR + "widgets.CandidateItemArrowView"
            val emoji = BAR + "widgets.CandidateItemEmojiView"
            methods.filter {
                it.parameterCount == 2 && !it.parameterTypes[0].isPrimitive &&
                    (it.returnType == View::class.java || it.returnType.name == arrow)
            }.forEach { factory ->
                factory.hookAfter { p ->
                    val item = p.result as? ViewGroup ?: return@hookAfter
                    if (item.javaClass.name == arrow || item.javaClass.name == emoji) DoubaoCandidateFonts.row(item)
                }
            }
            // The candidate strip updates its padding in onSizeChanged (1.5.11)
            // or onMeasure (1.5.13). Only observe the one the host implements.
            val size = methods.firstOrNull {
                it.name == "onSizeChanged" && it.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE)
            } ?: methods.firstOrNull {
                it.name == "onMeasure" && it.parameterTypes.sameAs(Integer.TYPE, Integer.TYPE)
            }
            val visibility = methods.firstOrNull {
                it.name == "onVisibilityChanged" && it.parameterTypes.sameAs(View::class.java, Integer.TYPE)
            }
            for (method in listOfNotNull(size, visibility)) {
                method.hookAfter { p -> styleList(p.thisObject as View) }
            }
        }
        DoubaoPanels.install()
    }

    private fun bind(root: ViewGroup) {
        // A detached root can be reattached without repeating the mode setter.
        // Require all floating-mode markers, never infer it from screen width.
        roots.getOrPut(root) {
            root.layoutParams?.width == ViewGroup.LayoutParams.WRAP_CONTENT && root.clipToOutline &&
                root.child("drag_bar")?.visibility == View.VISIBLE &&
                (root.child("keyboard_whole")?.layoutParams?.width ?: 0) > 0
        }
        DoubaoPanels.bind(root)
        clearBackground(root.child("native_candidate_bar"))
        // The top divider belongs to InputView, a sibling of InputViewRoot.
        clearBackground((root.parent as? View)?.child("keyboard_top_border"))
        clearBackground(root.child("keyboard_whole_board_area_bottom"))
        clearBackground(root.child("keyboard_navigation_bar_padding_bottom"))
        clearBackground(root.child("keyboard_navigation_bar_padding"))
        // This is the host's dedicated background image. Leave the hit-test tree untouched.
        val image = root.child("input_view_image_bg") ?: return
        clearBackground(image)
        if (image.alpha != 0f) image.alpha = 0f
    }

    private fun clearBackground(view: View?) {
        if (view == null) return
        backdrops.getOrPut(view) { Backdrop(view.alpha, view.background) }
        if (view.background != null) view.background = null
    }

    fun floatingRadius(root: ViewGroup, requested: Float): Float {
        val res = root.resources
        val id = ids.getOrPut("dimen/float_keyboard_corner") {
            res.getIdentifier("float_keyboard_corner", "dimen", PACKAGE)
        }
        return if (id == 0) requested else minOf(requested, res.getDimension(id))
    }

    // Called after the board and bottom drag handle have both been laid out.
    // The material uses zero-size layout params and must regain its actual
    // bounds even when just the children were laid out again.
    fun updateFloating(root: ViewGroup) {
        if (!isFloating(root)) return
        val board = root.child("keyboard_whole") ?: return clearFrame(root)
        if (board === root || !board.isShown || board.width <= 0 || board.height <= 0) return clearFrame(root)
        val rect = Rect(0, 0, board.width, board.height)
        root.offsetDescendantRectToMyCoords(board, rect)
        if (!rect.intersect(0, 0, root.width, root.height)) return clearFrame(root)
        val requested = WeTypeSettings.readSnapshotXposed(root.resources).cornerRadius * root.resources.displayMetrics.density
        val radius = minOf(floatingRadius(root, requested), minOf(rect.width(), rect.height()) * .5f)
        val old = frames[root]
        val current = root.outlineProvider
        if (old == null || old.rect != rect || old.radius != radius || current !== old) {
            val previous = if (old != null && current === old) old.previous else current
            val frame = FloatingOutline(rect, radius, previous)
            frames[root] = frame
            root.outlineProvider = frame
        }
        render?.invoke(root, rect, radius)
    }

    private fun toolbar(container: View) {
        val icon = container.child("btn_logo") as? ImageView ?: return
        // Keep native images, tints, insets and async avatars untouched unless
        // a valid SVG is explicitly supplied for the DEFAULT toolbox style.
        val source = WeTypeSettings.getCustomIconPathXposed(icon.resources)
        if (source.isBlank()) {
            logos.remove(icon)?.let { restoreLogo(icon, it) }
            return
        }
        val custom = toolbox?.isDefault(container) == true
        val current = icon.drawable as? WeTypeIconDrawable
        val svg = if (custom) current ?: WeTypeIconDrawable { true } else null
        if (svg == null || !svg.hasCustomIcon(source)) {
            logos.remove(icon)?.let { restoreLogo(icon, it) }
            return
        }
        if (current == null) {
            val previous = logos[icon]
            val padding = Rect(icon.paddingLeft, icon.paddingTop, icon.paddingRight, icon.paddingBottom)
            logos[icon] = Logo(icon.drawable, icon.imageTintList ?: previous?.tint,
                icon.background ?: previous?.background,
                if (previous != null && padding == ZERO_PADDING) previous.padding else padding)
            icon.imageTintList = null
            icon.background = null
            icon.setImageDrawable(svg)
        }
        // The badge draws its own inset inside the full-size button.
        if (icon.paddingLeft != 0 || icon.paddingTop != 0 || icon.paddingRight != 0 || icon.paddingBottom != 0) {
            icon.setPadding(0, 0, 0, 0)
        }
        icon.invalidate()
    }

    private fun restoreLogo(icon: ImageView, old: Logo) {
        // If the host already installed a new image, its padding belongs to that new style.
        val ours = icon.drawable is WeTypeIconDrawable
        if (ours) icon.setImageDrawable(old.original)
        if (icon.imageTintList == null && old.tint != null) icon.imageTintList = old.tint
        if (icon.background == null && old.background != null) icon.background = old.background
        if (ours) with(old.padding) { icon.setPadding(left, top, right, bottom) }
    }

    private fun startInset(view: View?, dp: Int) {
        if (view == null) return
        padding.getOrPut(view) { view.paddingStart }
        val left = (dp * view.resources.displayMetrics.density).roundToInt()
        if (left != view.paddingStart) view.setPaddingRelative(left, view.paddingTop, view.paddingEnd, view.paddingBottom)
    }

    private fun styleList(view: View) {
        val settings = WeTypeSettings.readSnapshotXposed(view.resources)
        startInset(view.child("candidate_scroll"), settings.candidateBackgroundLeftMarginDp)
        startInset(view.child("candidate_pinyin_scroll"), settings.candidatePinyinLeftMarginDp)
        (view.child("candidate_pinyin_normal_text") as? TextView)?.let { DoubaoCandidateFonts.applyPinyin(it) }
        val pinyin = view.child("candidate_pinyin_highlight_text") as? TextView ?: return
        DoubaoCandidateFonts.applyPinyin(pinyin)
        val accent = settings.appearanceColors.getValue(CANDIDATE_COLOR_GROUP_ID)
        highlights.getOrPut(pinyin) { pinyin.textColors }
        if (pinyin.currentTextColor != accent) pinyin.setTextColor(accent)
    }

    private fun refreshCandidate(item: View) {
        val state = runCatching { item.getObjectAs<Int>("a") }.getOrNull()
        candidate(item, if (state != null) state == 1 else item in candidates)
    }

    private fun candidate(item: View, highlighted: Boolean) {
        val segments = item.javaClass.name == PINYIN_ITEM
        fun labels(change: (TextView) -> Unit) {
            if (item is TextView) change(item)
            if (item is ViewGroup) {
                val count = if (segments) item.childCount else minOf(item.childCount, 1)
                for (i in 0 until count) (item.getChildAt(i) as? TextView)?.let(change)
            }
        }
        labels { DoubaoCandidateFonts.apply(it) }
        if (!highlighted) {
            val old = candidates.remove(item) ?: return
            // Do not overwrite native pin highlighting or a recycled item's new style.
            if (item.background === old.surface) item.background = old.original
            labels { label ->
                val text = candidateLabels.remove(label)
                if (text != null && label.textColors === text.applied) label.setTextColor(text.original)
            }
            return
        }
        val dark = WeTypeSettings.isHostDarkMode(item.resources)
        val settings = WeTypeSettings.readSnapshotXposed(item.resources)
        val accent = settings.appearanceColors.getValue(CANDIDATE_COLOR_GROUP_ID)
        val style = candidates[item]?.takeIf { item.background === it.surface }
            ?: CandidateStyle(item.background).also { candidates[item] = it }
        val color = CandidateAppearance.fill(dark, settings.candidateBackgroundAlpha)
        val radius = CandidateAppearance.radius(settings.candidateBackgroundCorner, item.resources.displayMetrics.density)
        if (style.surface.color?.defaultColor != color) style.surface.setColor(color)
        if (style.surface.cornerRadius != radius) style.surface.cornerRadius = radius
        if (item.background !== style.surface) item.background = style.surface
        labels { label ->
            val target = if (segments && label.tag == 1) {
                CandidateAppearance.pronunciation(accent)
            } else accent
            val previous = candidateLabels[label]
            val native = if (previous != null && previous.applied === label.textColors) {
                previous.original
            } else label.textColors
            if (label.currentTextColor != target) label.setTextColor(target)
            candidateLabels[label] = TextStyle(native, label.textColors)
        }
    }

    fun reconcile(views: List<View>) {
        DoubaoCandidateFonts.refresh()
        fun visit(view: View) {
            when (view.javaClass.name) {
                ROOT -> if (view is ViewGroup) {
                    bind(view)
                }
                "com.bytedance.android.input.keyboard.InputView" -> clearBackground(view.child("keyboard_top_border"))
                BAR + "views.CandidateToolbarHostLayout" -> clearBackground(view)
                IDLE -> toolbar(view)
                "com.bytedance.common_biz.tool_box.ToolboxItemView" -> DoubaoPanels.styleCard(view)
                LIST -> styleList(view)
                ITEM, PINYIN_ITEM, PHRASE_ITEM -> refreshCandidate(view)
                DoubaoKeyboard.VIEW -> DoubaoKeyboard.redraw(view)
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        views.forEach(::visit)
        DoubaoPopups.refresh()
    }

    fun release() {
        DoubaoCandidateFonts.release()
        DoubaoPanels.release()
        clearFloating()
        roots.clear()
        DoubaoFloatingLayout.clear()
        candidateLabels.forEach { (v, style) ->
            if (v.textColors === style.applied) v.setTextColor(style.original)
        }
        candidateLabels.clear()
        candidates.forEach { (v, style) -> if (v.background === style.surface) v.background = style.original }
        candidates.clear()
        highlights.forEach { (v, colors) -> v.setTextColor(colors) }
        highlights.clear()
        padding.forEach { (v, x) -> v.setPaddingRelative(x, v.paddingTop, v.paddingEnd, v.paddingBottom) }
        padding.clear()
        logos.forEach { (icon, old) -> restoreLogo(icon, old) }
        logos.clear()
        toolbox = null
        backdrops.forEach { (v, bg) -> v.alpha = bg.alpha; v.background = bg.background }
        backdrops.clear()
        render = null
        remove = null
    }
}
