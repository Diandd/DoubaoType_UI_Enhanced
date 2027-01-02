package io.github.diandd.douimehook.wetype.hook

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.*
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.util.WeakHashMap

// Use the same scale and integer rounding as the host's clipboard text row.
internal fun clipboardCandidateSize(size: Int, mode: Int?): Float = when (mode) {
    1 -> (size * .9).toInt()
    2 -> (size * .8).toInt()
    else -> size
}.toFloat()

/** 1.5.11 attaches its tool pages lazily as siblings of KeyboardView. */
internal object DoubaoPanels {
    private const val PACKAGE = "com.bytedance.android.doubaoime"
    private const val INPUT = "com.bytedance.android.input.keyboard."
    private const val TOOLS = "com.bytedance.common_biz.tool_box."
    private const val TOOLBAR = INPUT + "toolbar.container.ImeToolBarContainer"
    private const val CLIPBOARD = INPUT + "toolbar.clipboard.ToolbarClipboardLayoutImpl"
    private const val CLIPBOARD_PAGE = INPUT + "clipboardcommonphrase.ClipboardCommonPhraseContainer"
    private val segmentationPages = setOf(
        INPUT + "word_segmentation.WordSegmentationLayout",
        INPUT + "word_segmentation.WordSegmentationLayoutNew"
    )
    private const val HINTS = INPUT + "toolbar.hints.ToolBarHintsLayoutImpl"
    private const val SPEECH = "com.bytedance.android.input.speech.view."
    private const val WRITER = INPUT + "aiwrite.AiPanelView"
    private const val TRANSLATION = INPUT + "translation.TranslationPanel"
    private const val TIP = "com.bytedance.common_biz.ui.tooltip.ImeTooltipView"
    private const val CANDIDATE_TIP = "com.bytedance.common_biz.tool_bar.view.views.CandidateTipView"
    private const val MORE = "com.bytedance.common_biz.more_candidate.MoreCandidateView"
    private const val SPLIT = "com.bytedance.common_biz.more_candidate.Pinyin9SplitCandidateView"
    private const val STRETCH = INPUT + "areacontrol.StretchView"
    private const val LOOKUP = INPUT + "handwriting.HandWritingLookupBoardView"
    private const val EMOJI = INPUT + "emoji.EmojiLayout"
    private val toolbarPages = setOf(CLIPBOARD, HINTS)
    private val pages = setOf(
        TOOLS + "ToolboxKeyboardView", MORE,
        EMOJI, INPUT + "gif.list_layout.ImeEmoticonsLayout",
        CLIPBOARD_PAGE,
        INPUT + "ClipboardHistory.ClipboardHistoryView", INPUT + "commonphrase.CommonPhraseView",
        INPUT + "custom_symbol.KeyboardCustomSymbolLayout",
        INPUT + "WizardSelectChineseBoard", INPUT + "aichat.AiChatMenuView",
        WRITER, INPUT + "superassociation.SuperAssociationView", TRANSLATION,
        INPUT + "toolbar.clipboard.CrossDeviceClipboardPreviewView",
        INPUT + "toolbar.smartorganize.SmartOrganizeRichTextWarningView",
        INPUT + "ClipboardHistory.ClipboardHistoryClearView",
        INPUT + "ClipboardHistory.ClipboardHistorySettingsView",
        INPUT + "ImeKeyboardTitleBar", LOOKUP, INPUT + "handwriting.HandWritingBoardView",
        INPUT + "KeyboardTipView", TIP, CANDIDATE_TIP, STRETCH, SPLIT,
        SPEECH + "AsrEditorLayoutView", SPEECH + "AsrLongPressView", SPEECH + "AsrWaveView"
    ) + segmentationPages
    // Match stable, non-interactive backgrounds. Never change a selector or
    // the contents of an EditText, a list item or a permission prompt.
    private val cardNames = listOf(
        "cross_device_clipboard_card", "smart_organize_warning_card", "word_segmentation_content",
        "select_board_type_layout", "select_shuangpin_type_layout",
        "clipboard_clear_view_container", "clipboard_settings_view_scrollview",
        "clipboard_empty_view_container", "common_phrase_empty",
        "more_candidate_syllable_list"
    )
    private val watches = WeakHashMap<ViewGroup, Watch>()
    private val pageColors = listOf("navigation_bar_normal", "more_candidate_panel_bg",
        "more_candidate_content_bg", "system_keyboard_bk", "system_keyboard_bk_transparent",
        "asr_long_press_navigation_normal", "aiwriting_bk_navigation", "aiwriting_bk_navigation_night")
    private class Watch(root: ViewGroup) : ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
        val owner = WeakReference(root)
        val observer = WeakReference(root.viewTreeObserver)
        val surfaces = WeakHashMap<View, Drawable>()
        val skins = DoubaoSurfaces()
        val emojiBar = DoubaoEmojiBar()
        val cardIds = cardNames.mapNotNull { DoubaoViews.id(root, it).takeIf { id -> id != 0 } }.toSet()
        val rows = RowSurfaces()
        val crops = WeakHashMap<View, Crop>()
        private var candidates: WeakReference<ViewGroup>? = null
        private var candidatesShown = false
        var night: Int? = null
        var palette: Set<Int> = emptySet()
        val outlines = WeakHashMap<View, Pair<ViewOutlineProvider?, Boolean>>()
        val covered = WeakHashMap<View, Float>()
        // Doubao lays the panel out INVISIBLE, then reveals it when words arrive.
        // INVISIBLE -> VISIBLE does not require a layout. Only observe during expansion,
        // and rescan the view tree only when the visibility actually changes.
        fun trackCandidates(panel: ViewGroup?) {
            if (panel == null && candidates != null) {
                observer.get()?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                candidates = null
            } else if (panel != null && panel !== candidates?.get()) {
                if (candidates == null) observer.get()?.takeIf { it.isAlive }?.addOnPreDrawListener(this)
                candidates = WeakReference(panel)
            }
            candidatesShown = panel?.isShown == true
        }

        override fun onPreDraw(): Boolean {
            val panel = candidates?.get()
            if (panel == null || panel.visibility == View.GONE || panel.isShown != candidatesShown) {
                onGlobalLayout()
            }
            return true
        }

        override fun onGlobalLayout() {
            owner.get()?.let { root ->
                runCatching {
                    DoubaoViews.updateFloating(root)
                    update(root, this)
                }.onFailure { Log.e(it) }
            }
        }
    }

    // RecyclerView can swap visible rows without a global layout pass.
    // Keep the pre-draw listener only while a supported list is on screen.
    private class RowSurfaces : ViewTreeObserver.OnPreDrawListener {
        private val skins = DoubaoSurfaces()
        private val lists = WeakHashMap<ViewGroup, String>()
        private var observer: WeakReference<ViewTreeObserver>? = null
        private var style: DoubaoSurfaceStyle? = null
        val isEmpty get() = observer == null && skins.isEmpty

        fun begin() {
            lists.clear()
            style = null
        }

        fun add(list: ViewGroup, plateId: String, current: DoubaoSurfaceStyle) {
            lists[list] = plateId
            style = current
        }

        fun refresh() {
            val current = lists.keys.firstOrNull()?.viewTreeObserver
            val previous = observer?.get()
            if (previous !== current) {
                previous?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                current?.takeIf { it.isAlive }?.addOnPreDrawListener(this)
                observer = current?.let(::WeakReference)
            }
            onPreDraw()
        }

        override fun onPreDraw(): Boolean {
            val current = style
            if (current == null) {
                skins.finish(all = true)
                return true
            }
            skins.begin()
            for ((list, id) in lists) {
                if (!list.isShown) continue
                for (i in 0 until list.childCount) {
                    val row = list.getChildAt(i)
                    if (row.isSelected || row.isActivated || !row.isShown) continue
                    val plate = DoubaoViews.find(row, id) ?: continue
                    if (!plate.isSelected && !plate.isActivated) skins.apply(plate, current)
                }
            }
            skins.finish()
            return true
        }
    }

    // Match the window's top edge, including the side gutters of a docked IME.
    // Extend the bottom beyond the page so the native keyboard riser stays whole.
    private class TopEdge(val left: Int, val top: Int, val right: Int, val radius: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(left, top, right, view.height + radius.toInt() + 1, radius)
        }
    }

    private class Crop(val original: Rect?, val applied: Rect) {
        fun restore(view: View) {
            if (view.clipBounds == applied) view.clipBounds = original
        }
    }

    private val editors = WeakHashMap<ViewGroup, Boolean>()
    private object EditorListener : View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
            watches.values.toList().forEach { it.onGlobalLayout() }
        }
        override fun onViewAttachedToWindow(v: View) {
            if (v !is ViewGroup || editors[v] != false) return
            editors[v] = true
            v.viewTreeObserver.addOnGlobalLayoutListener(this)
            onGlobalLayout()
        }
        override fun onViewDetachedFromWindow(v: View) {
            if (v !is ViewGroup) return
            if (editors.remove(v) == true && v.viewTreeObserver.isAlive) {
                v.viewTreeObserver.removeOnGlobalLayoutListener(this)
            }
            v.removeOnAttachStateChangeListener(this)
            onGlobalLayout()
        }
    }

    private fun isEditor(view: ViewGroup) = view is LinearLayout &&
        DoubaoViews.find(view, "tabLeft") != null && DoubaoViews.find(view, "tabRight") != null &&
        DoubaoViews.find(view, "viewPager") != null && DoubaoViews.find(view, "indicatorLayout") != null

    private fun bindEditor(content: ViewGroup) {
        if (editors.containsKey(content)) return
        editors[content] = false
        content.addOnAttachStateChangeListener(EditorListener)
        if (content.isAttachedToWindow) EditorListener.onViewAttachedToWindow(content)
    }

    private class Card(val original: Drawable?) : GradientDrawable()
    private val cards = WeakHashMap<View, Card>()

    fun install() {
        // Observe Doubao's own window manager after showAtLocation. Never
        // intercept framework popups, clipboard APIs or editor gestures.
        DoubaoPopups.showMethod()?.hookAfter { p ->
            val popup = p[0] as? PopupWindow ?: return@hookAfter
            if (!popup.isShowing) return@hookAfter
            val content = popup.contentView as? ViewGroup ?: return@hookAfter
            if (isEditor(content)) bindEditor(content) else DoubaoPopups.bindWindow(popup)
        }
        loadClassOrNull(TOOLS + "ToolboxItemView")?.declaredMethods?.firstOrNull {
            it.name == "a" && it.parameterCount == 0 && it.returnType == Void.TYPE
        }?.hookAfter { styleCard(it.thisObject as View) }
        DoubaoPopups.install()
        installClipboardImageTitle()
        installClipboardReturn()
    }

    // Doubao reports the edit result and source to this guide after committing.
    // Leave clipboard contents and the host's click/selection handlers untouched.
    private fun installClipboardReturn() {
        val guide = loadClassOrNull(INPUT + "tooltip.guide.AutoSpaceDeleteGuide") ?: return
        val editor = loadClassOrNull("com.bytedance.android.input.editor.InputConnectionWrapper") ?: return
        val string = String::class.java
        val commit = guide.declaredMethods.singleOrNull {
            Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.sameAs(editor, java.lang.Boolean.TYPE, Integer.TYPE, string,
                    string, string, java.lang.Boolean.TYPE, string, Integer.TYPE)
        } ?: return
        commit.hookAfter { event ->
            if (event[1] != true) return@hookAfter
            when (event[5]) {
                "clipboard", "clipboard_segmentation" -> returnFromClipboard()
            }
        }
    }

    private fun returnFromClipboard() {
        if (Looper.myLooper() != Looper.getMainLooper() || !WeTypeSettings.readProfilesXposed().returnAfterPaste) return
        for (root in watches.keys) {
            val history = DoubaoViews.find(root, "clipboard_history_recycler_view") ?: continue
            val back = DoubaoViews.find(root, "btn_close_clipboard_common_phrase") ?: continue
            if (!history.isShown || !back.isShown || !back.isEnabled) continue
            // Let the row finish processing, then use the panel's own return action.
            HookEnvironment.postTracked(back) {
                if (history.isShown && back.isShown && back.isEnabled) back.callOnClick()
            }
            return
        }
    }

    // The host applies the candidate setting to clipboard text but hardcodes
    // 19dp on the cross-device item on every bind, including recycled rows.
    private fun installClipboardImageTitle() {
        val adapter = loadClassOrNull(INPUT + "toolbar.clipboard.ToolbarClipboardAdapter") ?: return
        val bind = adapter.declaredMethods.firstOrNull {
            it.name == "onBindViewHolder" && it.parameterCount == 2 && it.parameterTypes[1] == Integer.TYPE
        } ?: return
        val settings = loadClassOrNull("com.bytedance.android.input.common.SettingsConfigNext") ?: return
        val read = runCatching { settings.getMethod("d", String::class.java) }.getOrNull() ?: return
        val mode = runCatching { loadClassOrNull(INPUT + "areacontrol.InputViewModel")?.getField("R") }.getOrNull()
        bind.hookAfter { param ->
            val row = param[0]?.getObjectAs<View>("itemView") ?: return@hookAfter
            val title = DoubaoViews.find(row, "toolbar_clipboard_cross_device_text") as? TextView ?: return@hookAfter
            val res = row.resources
            val imageTitle = res.getIdentifier("toolbar_clipboard_cross_other_device_image_title", "string", PACKAGE)
            if (imageTitle == 0 || !res.getText(imageTitle).contentEquals(title.text)) return@hookAfter
            val size = read.invoke(null, "candidate_font_size") as? Int ?: return@hookAfter
            if (size <= 0) return@hookAfter
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clipboardCandidateSize(size, mode?.getInt(null)))
        }
    }

    fun styleCard(tile: View) {
        val view = DoubaoViews.find(tile, "toolbox_item_content") ?: return
        val card = view.background as? Card ?: Card(view.background).also { cards[view] = it }
        DoubaoSurfaceStyle(view).apply(card)
        if (view.background !== card) view.background = card
    }

    fun bind(root: ViewGroup) {
        if (root.isAttachedToWindow && watches[root]?.observer?.get() !== root.viewTreeObserver) {
            unbind(root)
            val watch = Watch(root)
            watches[root] = watch
            root.viewTreeObserver.addOnGlobalLayoutListener(watch)
        }
        watches[root]?.onGlobalLayout()
    }

    private fun rect(view: View, parent: ViewGroup): Rect {
        val result = Rect(0, 0, view.width, view.height)
        if (view.rootView === parent.rootView && view.parent !== parent.parent) {
            parent.offsetDescendantRectToMyCoords(view, result)
        } else {
            val xy = IntArray(2)
            view.getLocationOnScreen(xy)
            result.offset(xy[0], xy[1])
            parent.getLocationOnScreen(xy)
            result.offset(-xy[0], -xy[1])
        }
        return result
    }

    // Clip drawing only. Keep layout, visibility, touch forwarding and native
    // clips intact, including a new clip installed by Doubao while the page is open.
    private fun updateCrops(watch: Watch, headers: Map<View, Int>) {
        for (view in watch.crops.keys.toList()) {
            if (view !in headers) watch.crops.remove(view)?.restore(view)
        }
        for ((view, bottom) in headers) {
            val current = view.clipBounds
            val prior = watch.crops[view]
            val original = if (prior != null && current == prior.applied) prior.original else current
            val crop = Rect(0, 0, view.width, bottom)
            if (original != null && !crop.intersect(original)) crop.setEmpty()
            if (current != crop) {
                watch.crops[view] = Crop(original, crop)
                view.clipBounds = crop
            } else if (prior?.applied != current) {
                watch.crops.remove(view)
            }
        }
    }

    private fun clipboardStrip(view: View): ViewGroup? {
        val content = DoubaoViews.find(view, "toolbar_clipboard_content_container") ?: return null
        val strip = content.parent as? ViewGroup ?: return null
        return strip.takeIf { it.isShown && DoubaoViews.find(it, "toolbar_clipboard_close") != null }
    }

    private fun update(root: ViewGroup, watch: Watch) {
        val area = DoubaoViews.find(root, "keyboard_main_container_area") as? ViewGroup ?: return
        val board = DoubaoViews.find(root, "keyboard_whole") as? ViewGroup ?: return
        val active = LinkedHashSet<ViewGroup>()
        val bar = DoubaoViews.find(area, "native_candidate_bar")
        // An anonymous clipboard layout can also be attached inside the bar.
        // Match only structural IDs and avoid scanning unrelated tool pages.
        val nested = bar?.let(::clipboardStrip)
        if (nested != null) active.add(nested)
        val idleTip = bar?.let { DoubaoViews.find(it, "idle_tip_tooltip") }
        if (idleTip is ViewGroup && idleTip.isShown && idleTip.javaClass.name == TIP) active.add(idleTip)
        val candidateTip = bar?.let { DoubaoViews.find(it, "candidate_tip_content") }
        (candidateTip?.parent as? ViewGroup)?.takeIf {
            it.isShown && it.javaClass.name == CANDIDATE_TIP
        }?.let(active::add)
        val editor = DoubaoViews.find(root, "common_phrase_edit_view")
        if (editor is ViewGroup && editor.isShown) active.add(editor)
        var candidates: ViewGroup? = null
        fun collect(parent: ViewGroup) {
            for (i in 0 until parent.childCount) {
                val page = parent.getChildAt(i) as? ViewGroup ?: continue
                if (parent === area && page.javaClass.name == MORE && page.visibility != View.GONE) {
                    candidates = page
                }
                if (page === editor || page === bar || !page.isShown) continue
                when (page.javaClass.name) {
                    TOOLBAR -> {
                        // The host container can span the whole keyboard. Its
                        // visible child owns the strip, never the key rows.
                        for (j in 0 until page.childCount) {
                            val strip = page.getChildAt(j) as? ViewGroup ?: continue
                            if (!strip.isShown) continue
                            if (strip.javaClass.name in toolbarPages || strip.javaClass.name in pages) active.add(strip)
                            else clipboardStrip(strip)?.let(active::add)
                        }
                    }
                    in toolbarPages, in pages -> active.add(page)
                    else -> if (parent === area && (isEditor(page) ||
                        (page is LinearLayout && DoubaoViews.find(page, "asr_editor_text_container") != null &&
                            DoubaoViews.find(page, "asr_candidate_box") != null) ||
                        page.id == DoubaoViews.id(root, "wizard_select_shuangpin_view") ||
                        page.id == DoubaoViews.id(root, "wizard_select_chinese_view"))) active.add(page)
                }
            }
        }
        collect(area)
        watch.trackCandidates(candidates)
        if (area !== board) collect(board)
        // AI writing and its toast are mounted beside InputViewRoot. Limit
        // this pass to siblings inside Doubao's own InputView.
        val input = root.parent as? ViewGroup
        if (input != null && input.javaClass.name == INPUT + "InputView") {
            for (i in 0 until input.childCount) {
                val sibling = input.getChildAt(i) as? ViewGroup ?: continue
                if (sibling === root || !sibling.isShown) continue
                if (sibling.javaClass.name == WRITER || sibling.javaClass.name == TIP ||
                    (sibling.javaClass == android.widget.FrameLayout::class.java &&
                        DoubaoViews.find(sibling, "toast_root") != null)) active.add(sibling)
            }
        }
        val headers = HashMap<View, Int>()
        if (editors.isNotEmpty() && area.isShown) {
            val areaBox = rect(area, root)
            for ((popup, attached) in editors) {
                if (!attached || !popup.isShown || popup.display?.displayId != root.display?.displayId) continue
                val box = rect(popup, root)
                box.offset(-areaBox.left, -areaBox.top)
                val header = doubaoUncoveredHeaderHeight(area.width, area.height,
                    box.left, box.top, box.right, box.bottom) ?: continue
                headers[area] = minOf(headers[area] ?: area.height, header)
                active.add(popup)
            }
        }
        watch.emojiBar.update(active.firstOrNull { it.javaClass.name == EMOJI })
        if (active.isEmpty() && watch.crops.isEmpty() && watch.covered.isEmpty() && watch.outlines.isEmpty() &&
            watch.surfaces.isEmpty() && watch.skins.isEmpty && watch.rows.isEmpty) return
        val masked = HashSet<View>()
        val surfaces = HashSet<View>()
        watch.rows.begin()
        watch.skins.begin()
        if (active.isNotEmpty()) {
            val night = root.resources.configuration.uiMode
            if (watch.night != night) {
                watch.palette = pageColors.mapNotNull { name ->
                    val id = root.resources.getIdentifier(name, "color", PACKAGE)
                    if (id == 0) null else root.context.getColor(id)
                }.toSet()
                watch.night = night
            }
            val boardBox = rect(board, root)
            val style = DoubaoSurfaceStyle(root)
            val floating = DoubaoViews.isFloating(root)
            val radius = if (floating) DoubaoViews.floatingRadius(root, style.windowRadius) else style.windowRadius
            for (page in active) {
                if (page.javaClass.name == CLIPBOARD_PAGE) maskClipboardHistory(page, masked)
                if (page.javaClass.name == TOOLS + "ToolboxKeyboardView") DoubaoMenu.update(page)
                if (isEditor(page)) watch.skins.apply(DoubaoViews.find(page, "viewPager"), style)
                when {
                    page === editor -> for (id in listOf("edit_view_common_phrase", "edit_view_common_phrase_code")) {
                        watch.skins.apply(DoubaoViews.find(page, id)?.parent as? View, style)
                    }
                    page.javaClass.name == SPLIT -> {
                        // The landscape nine-key strip creates a two-layer
                        // shadow and a solid syllable rail in code. Leave the
                        // stateful item selectors and tab marks to Doubao.
                        watch.skins.apply(page, style, plain = true)
                        val rail = runCatching { page.getObjectAs<View>("q") }.getOrNull()
                        if (rail?.background is ColorDrawable) strip(rail, watch)
                    }
                    page.javaClass.name == INPUT + "KeyboardTipView" ->
                        watch.skins.apply(page.getChildAt(0), style, floating = true)
                    page.javaClass.name == TRANSLATION -> {
                        // These two subviews have no resource IDs in 1.5.11.
                        val card = runCatching { page.getObjectAs<LinearLayout>("f") }.getOrNull()
                        val header = runCatching { page.getObjectAs<LinearLayout>("q") }.getOrNull()
                        watch.skins.apply(card, style)
                        if (header != null && header.background is ColorDrawable) strip(header, watch)
                    }
                    page.javaClass.name == WRITER -> {
                        // The host uses a full-page bitmap, not the IME palette.
                        if (page.width == 0 || page.height == 0) continue
                        val box = rect(page, root)
                        if (root.isShown && !boardBox.isEmpty && box.contains(boardBox)) {
                            strip(page, watch)
                            masked.add(root)
                        } else {
                            watch.skins.apply(page, style, floating = true, plain = true)
                        }
                    }
                }
                clearSurfaces(page, watch, surfaces, style)
                if (page.width <= 0 || page.height <= 0) continue
                val box = rect(page, root)
                val left = (if (floating) boardBox.left else 0) - box.left
                val right = (if (floating) boardBox.right else root.width) - box.left
                val top = boardBox.top - box.top
                val old = page.outlineProvider as? TopEdge
                if (radius > 0f && top <= 0 && -top < radius && right > left) {
                    watch.outlines.getOrPut(page) { page.outlineProvider to page.clipToOutline }
                    if (old == null || old.radius != radius || old.left != left || old.right != right || old.top != top) {
                        page.outlineProvider = TopEdge(left, top, right, radius)
                    }
                    if (!page.clipToOutline) page.clipToOutline = true
                } else restoreOutline(page, watch)
                // Transparent pages must not expose a still-visible native
                // keyboard underneath. Only mask siblings completely covered.
                if (page === nested || page === candidateTip?.parent || page.parent === input ||
                    page.javaClass.name == TIP || page.javaClass.name == STRETCH ||
                    page.javaClass.name == SPLIT || page.javaClass.name == INPUT + "KeyboardTipView" ||
                    page.javaClass.name == INPUT + "handwriting.HandWritingBoardView" ||
                    page.javaClass.name == SPEECH + "AsrWaveView" ||
                    page.javaClass.name == SPEECH + "AsrLongPressView") continue
                if (page.parent !== area || page.javaClass.name in toolbarPages) {
                    if (page.rootView === root.rootView && bar != null && bar.isShown &&
                        box.contains(rect(bar, root))) masked.add(bar)
                    continue
                }
                for (i in 0 until area.indexOfChild(page)) {
                    val sibling = area.getChildAt(i)
                    if (sibling !== bar && sibling.javaClass.name != DoubaoKeyboard.VIEW && sibling !in active) continue
                    if (sibling.visibility != View.VISIBLE || sibling.width == 0 || sibling.height == 0) continue
                    val below = rect(sibling, root)
                    if (page === candidates && (sibling === bar || sibling.javaClass.name == DoubaoKeyboard.VIEW)) {
                        // KeyboardView spans the whole area. MoreCandidateView starts
                        // at the candidate row, below the still-live pinyin strip.
                        val header = doubaoUncoveredHeaderHeight(
                            below.width(), below.height(), box.left - below.left, box.top - below.top,
                            box.right - below.left, box.bottom - below.top
                        )
                        if (header != null) headers[sibling] = header
                    } else if (box.contains(below)) masked.add(sibling)
                }
            }
        }
        updateCrops(watch, headers)
        restoreSurfaces(watch, surfaces)
        watch.skins.finish()
        watch.rows.refresh()
        for (view in watch.covered.keys.toList()) if (view !in masked) restoreAlpha(view, watch)
        for (view in masked) if (view.alpha != 0f) {
            watch.covered[view] = view.alpha
            view.alpha = 0f
        }
        for (view in watch.outlines.keys.toList()) if (view !in active) restoreOutline(view, watch)
    }

    // Long-press mounts the segmentation screen *inside* the clipboard page.
    // Keep its title and list from bleeding through the translucent overlay.
    // The normal covered-view pass restores their alpha on back or detach.
    private fun maskClipboardHistory(page: ViewGroup, masked: MutableSet<View>) {
        for (i in page.childCount - 1 downTo 1) {
            val overlay = page.getChildAt(i)
            if (!overlay.isShown || overlay.javaClass.name !in segmentationPages) continue
            val bounds = rect(overlay, page)
            for (j in 0 until i) {
                val below = page.getChildAt(j)
                if (below.isShown && bounds.contains(rect(below, page))) masked.add(below)
            }
            return
        }
    }

    private fun strip(view: View, watch: Watch) {
        val bg = view.background ?: return
        if (!bg.isStateful && !view.isSelected && view.backgroundTintList == null) {
            watch.surfaces[view] = bg
            view.background = null
        }
    }

    private fun clearSurfaces(view: View, watch: Watch, surfaces: MutableSet<View>, style: DoubaoSurfaceStyle) {
        if (!surfaces.add(view)) return
        val bg = view.background
        val color = when (bg) {
            is ColorDrawable -> bg.color
            is GradientDrawable -> bg.color?.defaultColor
            else -> null
        }
        val name = view.javaClass.name
        when {
            name == TIP || name == INPUT + "KeyboardTipView" ||
                view.id == DoubaoViews.id(view, "candidate_tip_content") ||
                view.id == DoubaoViews.id(view, "clipboard_history_word_seg_tip") ||
                view.id == DoubaoViews.id(view, "toast_root") ->
                    watch.skins.apply(view, style, floating = true)
            name == INPUT + "superassociation.SuperAssociationEditText" ||
                (view.id in watch.cardIds && bg is GradientDrawable) ||
                view.id == DoubaoViews.id(view, "more_candidate_syllable_list") ->
                    watch.skins.apply(view, style)
            color != null && color in watch.palette &&
                (view is ViewGroup || view.id == DoubaoViews.id(view, "lookup_write_filler")) ->
                    strip(view, watch)
        }
        if (view !is ViewGroup || name == TOOLS + "ToolboxItemView") return
        if (view is AbsListView || name.contains("RecyclerView")) {
            when (view.id) {
                DoubaoViews.id(view, "clipboard_history_recycler_view") ->
                    watch.rows.add(view, "clipboard_history_list_item_bg", style)
                DoubaoViews.id(view, "common_phrases_recycler_view") ->
                    watch.rows.add(view, "common_phrase_list_item_bg", style)
            }
            return
        }
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            if (child is ViewGroup || child.id == DoubaoViews.id(view, "lookup_write_filler") ||
                child.id == DoubaoViews.id(view, "clipboard_history_word_seg_tip") ||
                child.javaClass.name == INPUT + "superassociation.SuperAssociationEditText") {
                clearSurfaces(child, watch, surfaces, style)
            }
        }
    }

    private fun restoreSurfaces(watch: Watch, surfaces: Set<View>) {
        for (view in watch.surfaces.keys.toList()) if (view !in surfaces) {
            val bg = watch.surfaces.remove(view)
            if (view.background == null) view.background = bg
        }
    }

    private fun restoreOutline(view: View, watch: Watch) {
        val original = watch.outlines.remove(view) ?: return
        if (view.outlineProvider is TopEdge) {
            view.clipToOutline = original.second
            view.outlineProvider = original.first
        }
    }

    private fun restoreAlpha(view: View, watch: Watch) {
        val old = watch.covered.remove(view) ?: return
        if (view.alpha == 0f) view.alpha = old
    }

    fun unbind(root: ViewGroup) {
        val watch = watches.remove(root) ?: return
        watch.observer.get()?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(watch)
        watch.covered.keys.toList().forEach { restoreAlpha(it, watch) }
        watch.outlines.keys.toList().forEach { restoreOutline(it, watch) }
        watch.emojiBar.clear()
        watch.trackCandidates(null)
        updateCrops(watch, emptyMap())
        restoreSurfaces(watch, emptySet())
        watch.skins.finish(all = true)
        watch.rows.begin()
        watch.rows.refresh()
    }

    fun release() {
        watches.keys.toList().forEach(::unbind)
        editors.keys.toList().forEach { EditorListener.onViewDetachedFromWindow(it) }
        cards.forEach { (view, card) -> if (view.background === card) view.background = card.original }
        cards.clear()
        DoubaoMenu.release()
        DoubaoPopups.release()
    }
}
