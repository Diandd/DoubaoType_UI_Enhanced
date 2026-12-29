package io.github.diandd.douimehook.wetype.hook

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.core.graphics.drawable.toDrawable
import io.github.diandd.douimehook.xposed.Log
import io.github.diandd.douimehook.xposed.HookEnvironment
import io.github.diandd.douimehook.xposed.getObjectAs
import io.github.diandd.douimehook.xposed.hookAfter
import io.github.diandd.douimehook.xposed.hookBefore
import io.github.diandd.douimehook.xposed.invokeMethodAs
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.wetype.graphics.WeTypeHyperMaterial
import io.github.diandd.douimehook.wetype.graphics.WeTypeGlassHighlight
import io.github.diandd.douimehook.wetype.graphics.WeTypeGlassMaterial
import io.github.diandd.douimehook.wetype.graphics.WeTypeColorOsMaterial
import io.github.diandd.douimehook.wetype.graphics.WeTypeCornerRadii
import io.github.diandd.douimehook.wetype.graphics.createWeTypeContinuousRoundedPath
import io.github.diandd.douimehook.wetype.graphics.glassLightingOutset
import io.github.diandd.douimehook.wetype.settings.GlassMaterialOverrides
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val WETYPE_COLLAPSED_IME_HEIGHT_THRESHOLD_PX = 2
private const val COLOR_OS_GLOBAL_SEARCH = "com.heytap.quicksearchbox"
internal object WeTypeWindowHooks {
    private data class BackgroundStyle(
        val color: Int,
        val blurRadius: Int,
        val edgeHighlightEnabled: Boolean,
        val edgeHighlightIntensity: Int,
        val cornerRadii: WeTypeCornerRadii,
        val nightMode: Int,
        val density: Float,
        val hyperMaterialEnabled: Boolean,
        val hyperMaterialAvailable: Boolean,
        val colorOsBlurEnabled: Boolean
    )

    private class ContinuousCornerOutline(val cornerRadii: WeTypeCornerRadii) : ViewOutlineProvider() {
        private var cachedWidth = 0
        private var cachedHeight = 0
        private var cachedPath: Path? = null

        override fun getOutline(target: View, outline: Outline) {
            val width = target.width
            val height = target.height
            if (width <= 0 || height <= 0) return
            if (cachedPath == null || width != cachedWidth || height != cachedHeight) {
                cachedPath = createWeTypeContinuousRoundedPath(width.toFloat(), height.toFloat(), cornerRadii)
                cachedWidth = width
                cachedHeight = height
            }
            runCatching { outline.setPath(checkNotNull(cachedPath)) }.onFailure {
                outline.setRoundRect(0, 0, width, height, cornerRadii.maxRadius())
            }
        }
    }

    private data class WeTypeWindowState(
        var windowVisible: Boolean = false,
        var backgroundCarrier: View? = null,
        var glassLighting: View? = null,
        var carrierOverrides: GlassMaterialOverrides = GlassMaterialOverrides(),
        var hyperMaterial: WeTypeHyperMaterial? = null,
        var stopMaterialObserver: (() -> Unit)? = null,
        var window: WeakReference<Window>? = null,
        var originalNavigationBarAppearance: Int? = null,
        var resourceReconcilePending: Boolean = false,
        var backgroundDecorView: WeakReference<View>? = null,
        var backgroundObserver: WeakReference<ViewTreeObserver>? = null,
        var backgroundLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null,
        var backgroundPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null,
        var backgroundUpdatePending: Boolean = false,
        val backgroundContinuity: DoubaoBackgroundContinuity = DoubaoBackgroundContinuity(),
        var backgroundStyleDirty: Boolean = true,
        var backgroundStyle: BackgroundStyle? = null,
        var colorOsEffects: WeTypeColorOsMaterial.Effects = WeTypeColorOsMaterial.Effects(),
        var colorOsKeyDarkMode: Boolean? = null,
        var backgroundViewRoot: Any? = null,
        val backgroundBounds: Rect = Rect(),
        var awaitingBackgroundTexture: Boolean = false,
        var backgroundTextureWaiter: BackgroundTextureWaiter? = null,
        var startupFill: ColorDrawable? = null,
        var transparentWindowBackground: Drawable? = null,
        val locationBuffer: IntArray = IntArray(2),
        var computedVisibleImeHeightPx: Int? = null,
        var bottomLeftHardwareCornerRadius: Float? = null,
        var bottomRightHardwareCornerRadius: Float? = null,
        var originalWindowStateCaptured: Boolean = false,
        var originalWindowBackground: Drawable? = null,
        var originalWindowBlurRadius: Int? = null
    )

    private class BackgroundTextureWaiter(
        state: WeTypeWindowState,
        viewRoot: Any,
        val listener: Any
    ) {
        val state = WeakReference(state)
        val viewRoot = WeakReference(viewRoot)
        val dispatchPending = AtomicBoolean(false)
        @Volatile var readyTexture: SurfaceTexture? = null
    }

    private val backgroundTextureWaiters = IdentityHashMap<Any, BackgroundTextureWaiter>()
    private val hookedTextureListeners = HashSet<Method>()
    @Volatile private var hasBackgroundTextureWaiters = false
    private val weTypeWindowStates = WeakHashMap<Any, WeTypeWindowState>()
    private val floatingBackgroundStates = WeakHashMap<ViewGroup, WeTypeWindowState>()
    var refreshMiuiButtons: (() -> Unit)? = null
    private var miuiClipboardVisibilityProvider: (() -> Boolean)? = null
    @Volatile var colorOsKeyMaterialDarkMode: Boolean? = null
        private set

    fun setMiuiClipboardVisibilityProvider(provider: () -> Boolean) {
        miuiClipboardVisibilityProvider = provider
    }

    fun isMiuiClipboardActive(): Boolean = runCatching {
        miuiClipboardVisibilityProvider?.invoke() == true
    }.getOrDefault(false)

    private val ui by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val refresh = Runnable {
        DoubaoKeySounds.refresh()
        if (!WeTypeSettings.readProfilesXposed().undoDeletes) DoubaoDeleteUndo.clear()
        val services = synchronized(weTypeWindowStates) {
            weTypeWindowStates.keys.filterIsInstance<InputMethodService>()
        }
        for (service in services) {
            runCatching { reconcileCurrentInputMethodService(service) }.onFailure { Log.e(it) }
        }
    }

    // SharedPreferences is committed in :Setting. Refresh the main process after its
    // atomic backup/rename sequence, even if the IME window is already visible.
    private val themeRefresh = Runnable {
        val services = synchronized(weTypeWindowStates) {
            weTypeWindowStates.keys.filterIsInstance<InputMethodService>()
        }
        for (service in services) {
            if (service.isInputViewShown) {
                runCatching { refreshMiuiButtons?.invoke() }
                runCatching { scheduleWindowBlur(service) }.onFailure { Log.e(it) }
            }
        }
    }

    // A skin observation is made inside nativeDraw. Never invalidate the key bitmap from here.
    fun requestThemeRefresh() {
        ui.removeCallbacks(themeRefresh)
        ui.post(themeRefresh)
    }

    fun requestAppearanceRefresh() {
        ui.removeCallbacks(refresh)
        ui.postDelayed(refresh, 80L)
    }

    fun prepareForHotReload(): Boolean {
        WeTypeSettings.onHostAppearanceChanged = null
        ui.removeCallbacks(themeRefresh)
        ui.removeCallbacks(refresh)
        val states = synchronized(weTypeWindowStates) {
            weTypeWindowStates.values.toList()
        }
        val cleaned = runOnMainThreadBlocking {
            miuiClipboardVisibilityProvider = null
            refreshMiuiButtons = null
            colorOsKeyMaterialDarkMode = null
            WeTypeThemeMode.updateColorOsSearchSkin(false)
            DoubaoViews.clearFloating()
            states.forEach { state ->
                state.windowVisible = false
                removeBackgroundListeners(state)
                restoreColorOsNavigationAppearance(state)
                restoreWindowState(state)
                removeBackgroundCarrier(state)
            }
        }
        if (cleaned) {
            synchronized(weTypeWindowStates) {
                weTypeWindowStates.clear()
            }
        }
        return cleaned
    }

    fun hookWindowBlur() {
        WeTypeSettings.onHostAppearanceChanged = ::requestAppearanceRefresh
        DoubaoViews.setFloatingRenderer(::applyFloatingBackground, ::removeFloatingBackground)
        runCatching {
            val inputMethodService = loadClassOrNull("android.inputmethodservice.InputMethodService")
                ?: error("Failed to load InputMethodService")
            val hostService = loadClassOrNull("com.bytedance.android.doubaoime.ImeService") ?: inputMethodService

            hostService.getMethod(
                "onStartInputView",
                EditorInfo::class.java,
                Boolean::class.javaPrimitiveType
            ).hookAfter { param ->
                DoubaoDeleteUndo.clear()
                onWindowStage(param.thisObject, "onStartInputView")
                runCatching { refreshMiuiButtons?.invoke() }
                reconcileCurrentResourceViews(param.thisObject)
            }
            if (WeTypeColorOsMaterial.isSupported) {
                runCatching {
                    hostService.getMethod(
                        "onStartInputView",
                        EditorInfo::class.java,
                        Boolean::class.javaPrimitiveType
                    ).hookBefore { param ->
                        val service = param.thisObject as? InputMethodService ?: return@hookBefore
                        val editor = param.argumentOrNull(0) as? EditorInfo
                        // Shift and other programmatic keys can bind their fills before onWindowShown.
                        updateColorOsEditorTheme(service, editor)
                    }
                }.onFailure { Log.e(it) }
            }
            runCatching {
                hostService.getMethod("onWindowShown").hookAfter { param ->
                    onWindowStage(param.thisObject, "onWindowShown")
                    reconcileCurrentResourceViews(param.thisObject)
                }
            }
            runCatching {
                hostService.getMethod("updateFullscreenMode").hookAfter { param ->
                    onWindowStage(param.thisObject, "updateFullscreenMode")
                }
            }
            // Observe the final host result, including its normal/floating/hardware proxy.
            hostService.getMethod(
                "onComputeInsets",
                InputMethodService.Insets::class.java
            ).hookAfter { param ->
                onComputeInsets(param.thisObject, param.argumentOrNull(0) as? InputMethodService.Insets)
            }
            runCatching {
                hostService.getMethod("onWindowHidden").hookAfter { param ->
                    onWindowInactive(param.thisObject, removeCarrier = false)
                    WeTypeThemeMode.updateColorOsSearchSkin(false, (param.thisObject as? Context)?.resources?.configuration)
                }
            }
            runCatching {
                hostService.getMethod("hideWindow").hookAfter { param ->
                    onWindowInactive(param.thisObject, removeCarrier = false)
                }
            }
            runCatching {
                hostService.getMethod("onDestroy").hookAfter { param ->
                    onWindowInactive(param.thisObject, removeCarrier = true)
                    WeTypeThemeMode.updateColorOsSearchSkin(false, (param.thisObject as? Context)?.resources?.configuration)
                }
            }
            Log.i("Success: Hook Doubao window blur")
        }.onFailure {
            Log.i("Failed: Hook Doubao window blur")
            Log.i(it)
        }
    }

    fun reconcileCurrentInputMethodService(inputMethodService: InputMethodService) {
        // Hidden windows are initialized by their next onWindowShown callback.
        if (!inputMethodService.isInputViewShown) return
        val state = getWindowState(inputMethodService)
        state.windowVisible = true
        state.computedVisibleImeHeightPx = null
        scheduleWindowBlur(inputMethodService)
        reconcileCurrentResourceViews(inputMethodService)
    }

    private fun reconcileCurrentResourceViews(inputMethodService: Any) {
        val decorView = resolveInputMethodDecorView(inputMethodService) ?: return
        val state = getWindowState(inputMethodService)
        if (state.resourceReconcilePending) return
        state.resourceReconcilePending = true
        // Both lifecycle callbacks can run in the same turn. Reconcile once after the
        // host has finished installing its views; newly bound logos have their own hooks.
        if (!HookEnvironment.postTracked(decorView) {
                state.resourceReconcilePending = false
                if (state.windowVisible) {
                    DoubaoViews.reconcile(listOf(decorView))
                }
            }) {
            state.resourceReconcilePending = false
        }
    }

    private fun resolveInputMethodDecorView(inputMethodService: Any): View? = runCatching {
        (inputMethodService as? InputMethodService)?.window?.window?.decorView
    }.getOrNull()

    private fun onComputeInsets(inputMethodService: Any, insets: InputMethodService.Insets?) {
        runCatching {
            val state = getWindowState(inputMethodService)
            val window = (inputMethodService as? InputMethodService)?.window?.window ?: return@runCatching
            val rootHeight = window.decorView.rootView?.height?.takeIf { it > 0 }
                ?: window.decorView.height.takeIf { it > 0 }
                ?: return@runCatching
            insets ?: return@runCatching
            if (rootHeight - insets.visibleTopInsets <= WETYPE_COLLAPSED_IME_HEIGHT_THRESHOLD_PX &&
                state.windowVisible && isMiuiClipboardActive()
            ) {
                val inputFrame = readViewField(inputMethodService, "mInputFrame")
                if (inputFrame?.visibility == View.INVISIBLE && inputFrame.isAttachedToWindow &&
                    inputFrame.isLaidOut && inputFrame.height > 0
                ) {
                    // MIUI hides only the keys. Keep the visible and touchable IME area
                    // at its real frame so the system bottom bar does not collapse too.
                    inputFrame.getLocationInWindow(state.locationBuffer)
                    val top = state.locationBuffer[1]
                    if (top in 0 until rootHeight) {
                        insets.contentTopInsets = minOf(insets.contentTopInsets, top)
                        insets.visibleTopInsets = top
                    }
                }
            }
            val visibleImeHeight = (rootHeight - insets.visibleTopInsets).coerceAtLeast(0)
            val previousVisibleImeHeight = state.computedVisibleImeHeightPx
            state.computedVisibleImeHeightPx = visibleImeHeight

            // The host can report several heights during one layout. Commit only the
            // final one at pre-draw, without tearing down the visible material here.
            if (!state.windowVisible || visibleImeHeight == previousVisibleImeHeight) return@runCatching
            scheduleWindowBlur(inputMethodService, refreshStyle = false)
        }.onFailure {
            Log.i("Failed: Track WeType visible IME height")
            Log.i(it)
        }
    }

    private fun onWindowStage(inputMethodService: Any, stage: String) {
        runCatching {
            val state = getWindowState(inputMethodService)
            when (stage) {
                "onStartInputView" -> {
                    state.computedVisibleImeHeightPx = null
                }
                "onWindowShown" -> {
                    // HyperOS keeps the same bottom area when a hidden IME changes theme.
                    // Its navigation color callback need not run on the next show.
                    runCatching { refreshMiuiButtons?.invoke() }
                    if (!state.windowVisible) prepareBackgroundShow(state)
                    state.windowVisible = true
                    state.computedVisibleImeHeightPx = null
                }
                "updateFullscreenMode" -> {
                    if (!state.windowVisible) return@runCatching
                }
            }

            scheduleWindowBlur(inputMethodService)
        }.onFailure {
            Log.i("Failed: Handle WeType window stage")
            Log.i(it)
        }
    }

    private fun prepareBackgroundShow(state: WeTypeWindowState) {
        cancelBackgroundTextureWait(state)
        state.awaitingBackgroundTexture = true
        val carrier = state.backgroundCarrier ?: return
        val style = state.backgroundStyle ?: return
        if (!style.hyperMaterialEnabled) return
        val viewRoot = runCatching { carrier.invokeMethodAs<Any>("getViewRootImpl") }.getOrNull() ?: return
        if (awaitBackgroundTexture(state, viewRoot)) applyStartupFill(state, style)
    }

    private fun awaitBackgroundTexture(state: WeTypeWindowState, viewRoot: Any): Boolean {
        if (state.backgroundTextureWaiter?.viewRoot?.get() === viewRoot) return true
        return runCatching {
            val listener = checkNotNull(viewRoot.getObjectAs<Any>("mUpdateListener"))
            val method = listener.javaClass.getMethod("onFrameAvailable", SurfaceTexture::class.java)
            if (method !in hookedTextureListeners) {
                HookEnvironment.registerHook(method, "wetype-background-texture") { chain ->
                    // The steady-state callback does not allocate or inspect any views.
                    if (!hasBackgroundTextureWaiters) return@registerHook chain.proceed()
                    val result = chain.proceed()
                    runCatching {
                        val waiter = synchronized(backgroundTextureWaiters) {
                            backgroundTextureWaiters[chain.thisObject]
                        } ?: return@runCatching
                        val root = waiter.viewRoot.get() ?: return@runCatching
                        val texture = chain.args.firstOrNull() as? SurfaceTexture ?: return@runCatching
                        // Reject a late callback from the texture destroyed by the previous hide.
                        if (texture.isReleased || root.getObjectAs<Any>("mSurTex") !== texture) return@runCatching
                        val owner = waiter.state.get() ?: return@runCatching
                        waiter.readyTexture = texture
                        if (!waiter.dispatchPending.compareAndSet(false, true)) return@runCatching
                        val decor = owner.backgroundDecorView?.get() ?: owner.backgroundCarrier
                        if (decor == null || !HookEnvironment.postTracked(decor) {
                            waiter.dispatchPending.set(false)
                            if (owner.backgroundTextureWaiter !== waiter) return@postTracked
                            val ready = waiter.readyTexture ?: return@postTracked
                            // Material changes may replace the native texture before this task runs.
                            if (ready.isReleased || root.getObjectAs<Any>("mSurTex") !== ready) return@postTracked
                            synchronized(backgroundTextureWaiters) {
                                if (backgroundTextureWaiters[waiter.listener] !== waiter) return@postTracked
                                backgroundTextureWaiters.remove(waiter.listener)
                                hasBackgroundTextureWaiters = backgroundTextureWaiters.isNotEmpty()
                            }
                            owner.backgroundTextureWaiter = null
                            owner.awaitingBackgroundTexture = false
                            clearStartupFill(owner)
                        }) waiter.dispatchPending.set(false)
                    }.onFailure { Log.e(it) }
                    result
                }
                hookedTextureListeners.add(method)
            }
            state.backgroundTextureWaiter?.let { old ->
                synchronized(backgroundTextureWaiters) {
                    if (backgroundTextureWaiters[old.listener] === old) backgroundTextureWaiters.remove(old.listener)
                }
            }
            val waiter = BackgroundTextureWaiter(state, viewRoot, listener)
            state.backgroundTextureWaiter = waiter
            synchronized(backgroundTextureWaiters) {
                backgroundTextureWaiters[listener] = waiter
                hasBackgroundTextureWaiters = true
            }
            true
        }.getOrElse {
            cancelBackgroundTextureWait(state)
            Log.i("Failed: Observe WeType background texture")
            Log.e(it)
            false
        }
    }

    private fun applyStartupFill(state: WeTypeWindowState, style: BackgroundStyle) {
        if (!state.awaitingBackgroundTexture || state.backgroundTextureWaiter == null) return
        val carrier = state.backgroundCarrier ?: return
        val fill = state.startupFill ?: return
        if (carrier.foreground !== fill) return
        val color = if (state.carrierOverrides.glass != null) style.color else {
            WeTypeHyperMaterial.fallbackColor(style.nightMode == Configuration.UI_MODE_NIGHT_YES)
        }
        if (fill.color != color) fill.color = color
    }

    private fun clearStartupFill(state: WeTypeWindowState) {
        state.startupFill?.takeIf { it.color != Color.TRANSPARENT }?.color = Color.TRANSPARENT
    }

    private fun cancelBackgroundTextureWait(state: WeTypeWindowState) {
        state.backgroundTextureWaiter?.let { waiter ->
            synchronized(backgroundTextureWaiters) {
                if (backgroundTextureWaiters[waiter.listener] === waiter) backgroundTextureWaiters.remove(waiter.listener)
                hasBackgroundTextureWaiters = backgroundTextureWaiters.isNotEmpty()
            }
        }
        state.backgroundTextureWaiter = null
        state.awaitingBackgroundTexture = false
        clearStartupFill(state)
    }

    private fun scheduleWindowBlur(inputMethodService: Any, refreshStyle: Boolean = true) {
        val state = getWindowState(inputMethodService)
        if (!state.windowVisible) return
        val service = inputMethodService as? InputMethodService ?: return
        val window = service.window?.window ?: return
        val decorView = window.decorView
        if (refreshStyle && WeTypeColorOsMaterial.isSupported) {
            updateColorOsEditorTheme(service, service.currentInputEditorInfo)
        }
        val observer = decorView.viewTreeObserver
        if (!observer.isAlive) return
        if (state.window?.get() !== window) restoreColorOsNavigationAppearance(state)
        state.window = WeakReference(window)
        if (state.stopMaterialObserver == null) {
            val serviceReference = WeakReference(inputMethodService)
            state.stopMaterialObserver = observeMaterialAvailability(decorView.context) {
                serviceReference.get()?.let { scheduleWindowBlur(it) }
            }
        }
        val updateAlreadyPending = state.backgroundUpdatePending
        state.backgroundUpdatePending = true
        state.backgroundStyleDirty = state.backgroundStyleDirty || refreshStyle
        if (state.backgroundObserver?.get() === observer) {
            if (!updateAlreadyPending && refreshStyle) decorView.invalidate()
            return
        }
        removeBackgroundListeners(state)
        state.backgroundUpdatePending = true

        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            state.backgroundUpdatePending = true
        }
        val serviceReference = WeakReference(inputMethodService)
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            if (!state.backgroundUpdatePending) {
                true
            } else {
                // Re-arm on layout, insets or lifecycle events. Only a possible transient
                // collapse gets one additional check without an external event.
                state.backgroundUpdatePending = false
                runCatching {
                    if (!state.windowVisible) {
                        restoreBackgroundGeometry(state)
                        return@runCatching true
                    }
                    val service = serviceReference.get() as? InputMethodService ?: return@runCatching true
                    val context: Context = service
                    val window = service.window?.window ?: return@runCatching true
                    val latestDecorView = window.decorView
                    // A floating keyboard owns a separate backdrop. Never carry a full-width
                    // layer into it, even when the new insets have not arrived yet.
                    if (!latestDecorView.isShown || containsWeTypeDetachedKeyboardView(latestDecorView)) {
                        hideBackgroundCarrier(state)
                        return@runCatching true
                    }
                    val measured = collectBackgroundBounds(service, latestDecorView, state)
                    val continuity = state.backgroundContinuity
                    val update = continuity.resolve(
                        measured,
                        canRestore = measured !is WeTypeBackgroundUpdate.Ready &&
                            canRestoreDockedBackground(latestDecorView, state),
                        inputViewShown = measured == WeTypeBackgroundUpdate.Hidden && service.isInputViewShown
                    )
                    when (update) {
                        WeTypeBackgroundUpdate.PendingLayout -> {
                            // Parent layout resets our decorative views to zero height.
                            // Reuse the last geometry and the existing blur drawable together.
                            restoreBackgroundGeometry(state)
                            if (continuity.recheckCollapse) {
                                state.backgroundUpdatePending = true
                                latestDecorView.postInvalidateOnAnimation()
                            }
                        }
                        WeTypeBackgroundUpdate.Hidden -> hideBackgroundCarrier(state)
                        is WeTypeBackgroundUpdate.Ready ->
                            applyBackgroundCarrier(window, latestDecorView, context, state, update.bounds)
                    }
                    true
                }.getOrElse {
                    Log.i("Failed: Apply WeType background before drawing")
                    Log.i(it)
                    true
                }
            }
        }
        state.backgroundDecorView = WeakReference(decorView)
        state.backgroundObserver = WeakReference(observer)
        state.backgroundLayoutListener = layoutListener
        state.backgroundPreDrawListener = preDrawListener
        observer.addOnGlobalLayoutListener(layoutListener)
        observer.addOnPreDrawListener(preDrawListener)
        decorView.invalidate()
    }

    private fun removeBackgroundListeners(state: WeTypeWindowState) {
        // Attaching a window can merge its floating observer into a new live observer.
        listOfNotNull(
            state.backgroundObserver?.get(),
            state.backgroundDecorView?.get()?.viewTreeObserver
        ).distinct().filter { it.isAlive }.forEach { observer ->
            state.backgroundLayoutListener?.let(observer::removeOnGlobalLayoutListener)
            state.backgroundPreDrawListener?.let(observer::removeOnPreDrawListener)
        }
        state.backgroundDecorView = null
        state.backgroundObserver = null
        state.backgroundLayoutListener = null
        state.backgroundPreDrawListener = null
        state.backgroundContinuity.reset()
        state.backgroundUpdatePending = false
    }

    private fun getWindowState(inputMethodService: Any): WeTypeWindowState =
        synchronized(weTypeWindowStates) {
            weTypeWindowStates.getOrPut(inputMethodService) { WeTypeWindowState() }
        }

    private fun onWindowInactive(inputMethodService: Any, removeCarrier: Boolean) {
        DoubaoDeleteUndo.clear()
        runCatching {
            val state = getWindowState(inputMethodService)
            if (!state.windowVisible && !removeCarrier) return@runCatching
            state.windowVisible = false
            state.backgroundContinuity.reset()
            restoreColorOsNavigationAppearance(state)
            state.stopMaterialObserver?.invoke()
            state.stopMaterialObserver = null
            state.computedVisibleImeHeightPx = null
            // These callbacks precede the system's IME exit animation. Keep the
            // submitted background with the keys until their window leaves the screen.
            // A final framework relayout can reset our zero-height decorative children.
            // Repair geometry only on layout events, without polling or material reinitialization.
            state.backgroundUpdatePending = true
            if (removeCarrier) {
                removeBackgroundListeners(state)
                removeBackgroundCarrier(state)
                synchronized(weTypeWindowStates) {
                    weTypeWindowStates.remove(inputMethodService)
                }
            }
        }.onFailure {
            Log.i("Failed: Cleanup WeType window background")
            Log.i(it)
        }
    }

    private fun resolveCornerRadii(targetView: View, context: Context, state: WeTypeWindowState, cornerRadiusDp: Int): WeTypeCornerRadii {
        val topRadius = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_DIP,
            cornerRadiusDp.toFloat(),
            context.resources.displayMetrics
        )
        val insets = targetView.rootWindowInsets
        if (insets != null) {
            state.bottomLeftHardwareCornerRadius = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat()
            state.bottomRightHardwareCornerRadius = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat()
        }
        return WeTypeCornerRadii(
            topLeft = topRadius,
            topRight = topRadius,
            bottomRight = state.bottomRightHardwareCornerRadius ?: topRadius,
            bottomLeft = state.bottomLeftHardwareCornerRadius ?: topRadius
        )
    }

    private fun collectBackgroundBounds(
        inputMethodService: Any,
        decorView: View,
        state: WeTypeWindowState
    ): WeTypeBackgroundUpdate {
        val location = state.locationBuffer
        val visibleHeight = state.computedVisibleImeHeightPx
        val miuiClipboard = isMiuiClipboardActive()
        if (!miuiClipboard && visibleHeight != null && visibleHeight <= WETYPE_COLLAPSED_IME_HEIGHT_THRESHOLD_PX) {
            return WeTypeBackgroundUpdate.Hidden
        }
        val clipboard = miuiClipboard &&
            readViewField(inputMethodService, "mInputFrame")?.visibility == View.INVISIBLE
        fun anchor(name: String): WeTypeBackgroundLayout? {
            val view = DoubaoViews.find(decorView, name) ?: return null
            val layout = view.toBackgroundLayout(location)
            // The MIUI clipboard temporarily hides the input frame, not the IME.
            return if (clipboard && view.visibility == View.VISIBLE) layout.copy(isShown = true) else layout
        }
        return resolveDoubaoBackgroundUpdate(
            decorView.toBackgroundLayout(location),
            board = anchor("keyboard_whole"),
            toolbar = anchor("native_candidate_bar"),
            input = anchor("ime_inputview"),
            visibleImeHeight = visibleHeight
        )
    }

    private fun readViewField(inputMethodService: Any, fieldName: String): View? =
        runCatching { inputMethodService.getObjectAs<View>(fieldName) }.getOrNull()

    private fun View.toBackgroundLayout(location: IntArray): WeTypeBackgroundLayout {
        getLocationInWindow(location)
        return WeTypeBackgroundLayout(
            windowTop = location[1],
            height = height,
            isShown = isShown,
            isLaidOut = isAttachedToWindow && isLaidOut,
            isLayoutRequested = isLayoutRequested
        )
    }

    private fun applyBackgroundCarrier(
        window: Window,
        decorView: View,
        context: Context,
        state: WeTypeWindowState,
        bounds: WeTypeBackgroundBounds
    ) {
        val decorGroup = decorView as? ViewGroup ?: return
        val backgroundHeight = bounds.height
        val settings = WeTypeSettings.readSnapshotXposed(context.resources)
        val cornerRadii = resolveCornerRadii(decorView, context, state, settings.cornerRadius)
        if (backgroundHeight < cornerRadii.maxRadius()) {
            hideBackgroundCarrier(state)
            return
        }
        if (!state.originalWindowStateCaptured) {
            state.originalWindowBackground = decorView.background
            state.originalWindowBlurRadius = runCatching {
                Window::class.java.getMethod("getBackgroundBlurRadius").invoke(window) as? Int
            }.getOrNull()
            state.originalWindowStateCaptured = true
        }
        if (state.backgroundStyleDirty) {
            val transparent = state.transparentWindowBackground
                ?: Color.TRANSPARENT.toDrawable().also { state.transparentWindowBackground = it }
            if (decorView.background !== transparent) {
                window.setBackgroundBlurRadius(0)
                window.setBackgroundDrawable(transparent)
            }
        }

        applyBackgroundSurface(decorGroup, context, state, cornerRadii, bounds.top, backgroundHeight)
        updateColorOsNavigationAppearance(window, state)
    }

    private fun updateColorOsNavigationAppearance(window: Window, state: WeTypeWindowState) {
        val style = state.backgroundStyle
        if (style?.colorOsBlurEnabled != true) {
            restoreColorOsNavigationAppearance(state)
            return
        }
        val controller = window.insetsController ?: return
        // The IME navigation bar uses this bit for both the dismiss and picker icons.
        val mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val appearance = controller.systemBarsAppearance and mask
        if (state.originalNavigationBarAppearance == null) state.originalNavigationBarAppearance = appearance
        val desired = if (style.nightMode == Configuration.UI_MODE_NIGHT_YES) 0 else mask
        if (appearance != desired) controller.setSystemBarsAppearance(desired, mask)
    }

    private fun restoreColorOsNavigationAppearance(state: WeTypeWindowState) {
        val appearance = state.originalNavigationBarAppearance ?: return
        state.originalNavigationBarAppearance = null
        state.window?.get()?.insetsController?.setSystemBarsAppearance(
            appearance, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )
    }

    private fun applyFloatingBackground(root: ViewGroup, bounds: Rect, radius: Float) {
        val state = floatingBackgroundStates.getOrPut(root) { WeTypeWindowState() }
        val radii = WeTypeCornerRadii.uniform(radius)
        // The native drawable's optical outline excludes its transparent shadow
        // margins. Keep those margins out of the replacement material as well.
        applyBackgroundSurface(root, root.context, state, radii,
            bounds.top, bounds.height(), bounds.left, bounds.width())
        if (state.stopMaterialObserver == null) {
            val reference = WeakReference(root)
            state.stopMaterialObserver = observeMaterialAvailability(root.context) {
                state.backgroundStyleDirty = true
                reference.get()?.invalidate()
            }
        }
    }

    private fun removeFloatingBackground(root: ViewGroup) {
        floatingBackgroundStates.remove(root)?.let(::removeBackgroundCarrier)
    }

    private fun observeMaterialAvailability(context: Context, onChanged: () -> Unit): (() -> Unit)? =
        if (WeTypeColorOsMaterial.isSupported) WeTypeColorOsMaterial.observeEffects(context, onChanged)
        else WeTypeHyperMaterial.observeAvailability(context, onChanged)

    private fun colorOsMaterialEnabled(context: Context): Boolean = WeTypeSettings.readProfilesXposed()
        .profile(WeTypeThemeMode.isPreferredDarkMode(context.resources)).hyperMaterialEnabled

    private fun updateColorOsEditorTheme(service: InputMethodService, editor: EditorInfo?) {
        val useSearchSkin = editor?.packageName == COLOR_OS_GLOBAL_SEARCH &&
            colorOsMaterialEnabled(service) && WeTypeColorOsMaterial.readEffects(service).blur
        WeTypeThemeMode.updateColorOsSearchSkin(useSearchSkin, service.resources.configuration)
    }

    private fun applyBackgroundSurface(
        parent: ViewGroup,
        context: Context,
        state: WeTypeWindowState,
        cornerRadii: WeTypeCornerRadii,
        top: Int,
        height: Int,
        left: Int = 0,
        width: Int = parent.width
    ) {
        val settings = WeTypeSettings.readSnapshotXposed(context.resources)
        val isColorOs = WeTypeColorOsMaterial.isSupported
        val useColorOsMaterial = isColorOs && colorOsMaterialEnabled(context)
        val hyperMaterialEnabled = settings.hyperMaterialEnabled && !isColorOs
        val overrides = if (hyperMaterialEnabled && WeTypeHyperMaterial.areGlassOverridesAvailable()) {
            settings.glassOverrides
        } else GlassMaterialOverrides()
        val carrier = ensureBackgroundCarrier(context, parent, state, overrides)
        carrier.visibility = View.VISIBLE
        val isDark = WeTypeSettings.isHostDarkMode(context.resources)
        if (isColorOs) {
            if (state.backgroundStyleDirty || state.backgroundStyle == null) {
                state.colorOsEffects = WeTypeColorOsMaterial.readEffects(context)
            }
            val keyMaterial = isDark.takeIf { useColorOsMaterial && state.colorOsEffects.stroke }
            colorOsKeyMaterialDarkMode = keyMaterial
            if (state.colorOsKeyDarkMode != keyMaterial) {
                state.colorOsKeyDarkMode = keyMaterial
                // The floating popup draws the keys beside its background container.
                invalidateColorOsKeys(if (state.windowVisible) parent else parent.parent as? View ?: parent)
            }
        }
        val style = BackgroundStyle(
            color = settings.backgroundColor,
            blurRadius = settings.blurRadius,
            edgeHighlightEnabled = settings.edgeHighlightEnabled,
            edgeHighlightIntensity = settings.edgeHighlightIntensity,
            cornerRadii = cornerRadii,
            nightMode = if (isDark) {
                Configuration.UI_MODE_NIGHT_YES
            } else Configuration.UI_MODE_NIGHT_NO,
            density = context.resources.displayMetrics.density,
            hyperMaterialEnabled = hyperMaterialEnabled,
            hyperMaterialAvailable = if (isColorOs) false else if (state.backgroundStyleDirty || state.backgroundStyle == null) {
                WeTypeHyperMaterial.isAvailable(context)
            } else checkNotNull(state.backgroundStyle).hyperMaterialAvailable,
            colorOsBlurEnabled = useColorOsMaterial && state.colorOsEffects.blur
        )
        val viewRoot = if (state.backgroundStyleDirty || carrier.background == null) {
            runCatching { carrier.invokeMethodAs<Any>("getViewRootImpl") }.getOrNull()
        } else {
            state.backgroundViewRoot
        }
        if (style.hyperMaterialEnabled && state.windowVisible && state.backgroundViewRoot !== viewRoot) {
            cancelBackgroundTextureWait(state)
            state.awaitingBackgroundTexture = true
        }
        if (state.awaitingBackgroundTexture && style.hyperMaterialEnabled && viewRoot != null) {
            awaitBackgroundTexture(state, viewRoot)
        }
        if (carrier.background == null || state.backgroundStyle != style || state.backgroundViewRoot !== viewRoot) {
            applyContinuousCornerOutline(carrier, cornerRadii)
            val material = checkNotNull(state.hyperMaterial)
            val glass = if (!style.hyperMaterialEnabled && !style.colorOsBlurEnabled) {
                WeTypeGlassMaterial(isDark, style.color, style.blurRadius, style.density)
            } else null
            if (glass != null && style.edgeHighlightEnabled && style.edgeHighlightIntensity > 0) {
                val lighting = state.glassLighting ?: View(context).apply {
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }.also {
                    parent.addView(it, parent.indexOfChild(carrier) + 1, FrameLayout.LayoutParams(0, 0))
                    state.glassLighting = it
                }
                lighting.background = InsetDrawable(
                    WeTypeGlassHighlight(glass, cornerRadii, style.edgeHighlightIntensity),
                    glassLightingOutset(style.density)
                )
            } else {
                removeGlassLighting(state)
            }
            if (style.hyperMaterialEnabled) {
                // Native blur admission belongs to the window attachment. Ordinary
                // hide/show reuses it; a new ViewRoot must configure it again.
                if (state.backgroundViewRoot !== viewRoot) material.clear()
                // Remove the old blur/bloom drawable before enabling the system material.
                carrier.background = Color.TRANSPARENT.toDrawable()
                if (!material.apply(style.nightMode == Configuration.UI_MODE_NIGHT_YES, style.color)) {
                    cancelBackgroundTextureWait(state)
                    // An invocation failure keeps the keyboard legible without custom effects.
                    carrier.background = createTintDrawable(WeTypeHyperMaterial.fallbackColor(style.nightMode == Configuration.UI_MODE_NIGHT_YES), cornerRadii)
                }
            } else {
                cancelBackgroundTextureWait(state)
                material.clear()
                carrier.background = if (style.colorOsBlurEnabled) {
                    WeTypeColorOsMaterial.createBackground(carrier, isDark, cornerRadii)
                        ?: createTintDrawable(WeTypeColorOsMaterial.backgroundTint(isDark), cornerRadii)
                } else createBackgroundDrawable(carrier, checkNotNull(glass), cornerRadii)
            }
            state.backgroundStyle = style
            state.backgroundViewRoot = viewRoot
        }
        if (style.hyperMaterialEnabled) applyStartupFill(state, style)
        state.backgroundStyleDirty = false
        // This decorative child keeps a zero-height layout spec. Its rendered bounds must
        // not feed back into the IME's measurement or the app-facing inset calculation.
        state.backgroundBounds.set(left, top, left + width, top + height)
        layoutBackgroundLayers(carrier, state, style)
    }

    private fun invalidateColorOsKeys(view: View) {
        if (view.visibility != View.VISIBLE) return
        view.invalidate()
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) invalidateColorOsKeys(view.getChildAt(index))
        }
    }

    private fun restoreBackgroundGeometry(state: WeTypeWindowState) {
        val carrier = state.backgroundCarrier ?: return
        val style = state.backgroundStyle ?: return
        if (!carrier.isAttachedToWindow || carrier.visibility != View.VISIBLE ||
            carrier.parent !== state.backgroundDecorView?.get() || state.backgroundBounds.isEmpty
        ) return
        layoutBackgroundLayers(carrier, state, style)
    }

    private fun layoutBackgroundLayers(carrier: View, state: WeTypeWindowState, style: BackgroundStyle) {
        layoutBackgroundCarrier(carrier, state.backgroundBounds)
        state.glassLighting?.let { lighting ->
            layoutBackgroundCarrier(lighting, state.backgroundBounds, glassLightingOutset(style.density))
            lighting.visibility = carrier.visibility
        }
        // The glass child and shadow sibling have zero-sized layout specs too.
        // updateGeometry restores their bounds while retaining its shader/style caches.
        if (style.hyperMaterialEnabled) state.hyperMaterial?.updateGeometry(style.cornerRadii)
    }

    private fun layoutBackgroundCarrier(carrier: View, bounds: Rect, outset: Int = 0) {
        val width = bounds.width() + outset * 2
        val height = bounds.height() + outset * 2
        val left = bounds.left - outset
        val top = bounds.top - outset
        if (carrier.width != width || carrier.height != height || carrier.left != left || carrier.top != top) {
            carrier.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            carrier.layout(left, top, left + width, top + height)
            carrier.invalidateOutline()
        }
    }

    private fun ensureBackgroundCarrier(
        context: Context,
        decorGroup: ViewGroup,
        state: WeTypeWindowState,
        overrides: GlassMaterialOverrides
    ): View {
        val existing = state.backgroundCarrier?.takeIf { it.parent === decorGroup && state.carrierOverrides == overrides }
        if (existing != null) return existing

        state.backgroundCarrier?.let { oldCarrier ->
            removeGlassLighting(state)
            clearStartupFill(state)
            state.hyperMaterial?.clear()
            (oldCarrier.parent as? ViewGroup)?.removeView(oldCarrier)
            state.backgroundStyle = null
            state.backgroundViewRoot = null
        }
        val carrier = FrameLayout(context).apply {
            visibility = View.INVISIBLE
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            // Changing a foreground drawable requests layout; changing its color does not.
            // ColorDrawable skips drawing entirely while its color is transparent.
            foreground = ColorDrawable(Color.TRANSPARENT)
        }

        decorGroup.addView(
            carrier,
            0,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)
        )
        state.backgroundCarrier = carrier
        state.startupFill = carrier.foreground as ColorDrawable
        state.backgroundBounds.setEmpty()
        // A fresh RenderNode restores actual ROM defaults when an override is cleared.
        state.carrierOverrides = overrides
        state.hyperMaterial = WeTypeHyperMaterial(carrier, overrides)
        return carrier
    }

    private fun canRestoreDockedBackground(decor: View, state: WeTypeWindowState): Boolean {
        val carrier = state.backgroundCarrier ?: return false
        val bounds = state.backgroundBounds
        return carrier.isAttachedToWindow && carrier.visibility == View.VISIBLE &&
            carrier.parent === decor && state.backgroundDecorView?.get() === decor &&
            state.backgroundStyle != null && !bounds.isEmpty && bounds.left == 0 &&
            bounds.right == decor.width && bounds.bottom == decor.height
    }

    private fun containsWeTypeDetachedKeyboardView(view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (DoubaoViews.isFloating(view)) return true

        val group = view as? ViewGroup ?: return false
        for (index in 0 until group.childCount) {
            if (containsWeTypeDetachedKeyboardView(group.getChildAt(index))) return true
        }
        return false
    }

    private fun hideBackgroundCarrier(state: WeTypeWindowState) {
        state.backgroundContinuity.reset()
        cancelBackgroundTextureWait(state)
        restoreColorOsNavigationAppearance(state)
        val carrier = state.backgroundCarrier ?: return
        carrier.visibility = View.INVISIBLE
        state.glassLighting?.visibility = View.INVISIBLE
        if (state.backgroundStyle?.hyperMaterialEnabled == true) {
            state.hyperMaterial?.clear()
            state.backgroundStyle = null
        }
        // Retain the ordinary blur/bloom paths across hide/show. Recheck the ViewRoot
        // before reuse because its blur drawable belongs to that window attachment.
        state.backgroundStyleDirty = true
    }

    private fun removeGlassLighting(state: WeTypeWindowState) {
        val lighting = state.glassLighting ?: return
        (lighting.parent as? ViewGroup)?.removeView(lighting)
        state.glassLighting = null
    }

    private fun removeBackgroundCarrier(state: WeTypeWindowState) {
        cancelBackgroundTextureWait(state)
        removeGlassLighting(state)
        state.stopMaterialObserver?.invoke()
        state.stopMaterialObserver = null
        state.hyperMaterial?.clear()
        state.hyperMaterial = null
        val carrier = state.backgroundCarrier ?: return
        (carrier.parent as? ViewGroup)?.removeView(carrier)
        state.backgroundCarrier = null
        state.startupFill = null
        state.backgroundBounds.setEmpty()
        state.backgroundStyle = null
        state.backgroundViewRoot = null
        state.window = null
    }

    private fun restoreWindowState(state: WeTypeWindowState) {
        if (!state.originalWindowStateCaptured) return
        val window = state.window?.get() ?: return
        runCatching {
            window.setBackgroundBlurRadius(state.originalWindowBlurRadius ?: 0)
            window.setBackgroundDrawable(state.originalWindowBackground)
        }
        state.originalWindowStateCaptured = false
        state.originalWindowBackground = null
        state.originalWindowBlurRadius = null
    }

    private fun createBackgroundDrawable(
        targetView: View,
        material: WeTypeGlassMaterial,
        corners: WeTypeCornerRadii
    ): Drawable {
        val blurDrawable = if (material.windowRadius > 0) {
            createInternalBackgroundBlurDrawable(targetView, material.windowRadius, corners)
        } else null
        val tinted = blurDrawable != null && material.applyWindowFilter(blurDrawable)
        val tint = createTintDrawable(if (tinted) material.coating else material.fallbackTint, corners)
        return if (blurDrawable == null) tint else android.graphics.drawable.LayerDrawable(arrayOf(blurDrawable, tint))
    }

    private fun createInternalBackgroundBlurDrawable(targetView: View, blurRadius: Int, cornerRadii: WeTypeCornerRadii): Drawable? {
        val viewRootImpl = runCatching { targetView.invokeMethodAs<Any>("getViewRootImpl") }.getOrNull() ?: return null
        val blurDrawable = runCatching { viewRootImpl.invokeMethodAs<Drawable>("createBackgroundBlurDrawable") }.getOrNull() ?: return null
        runCatching { blurDrawable.javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType).invoke(blurDrawable, blurRadius) }
        runCatching { blurDrawable.javaClass.getMethod("setColor", Int::class.javaPrimitiveType).invoke(blurDrawable, Color.TRANSPARENT) }
        runCatching {
            blurDrawable.javaClass.getMethod(
                "setCornerRadius",
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            ).invoke(
                blurDrawable,
                cornerRadii.topLeft,
                cornerRadii.topRight,
                cornerRadii.bottomLeft,
                cornerRadii.bottomRight
            )
        }.recoverCatching {
            blurDrawable.javaClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType)
                .invoke(blurDrawable, cornerRadii.maxRadius())
        }
        return blurDrawable
    }

    private fun createTintDrawable(color: Int, cornerRadii: WeTypeCornerRadii): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        this.cornerRadii = cornerRadii.toArray()
        setColor(color)
    }

    private fun applyContinuousCornerOutline(
        view: View,
        cornerRadii: WeTypeCornerRadii
    ) {
        val current = view.outlineProvider as? ContinuousCornerOutline
        if (current?.cornerRadii == cornerRadii && view.clipToOutline) return
        view.clipToOutline = true
        view.outlineProvider = ContinuousCornerOutline(cornerRadii)
        view.invalidateOutline()
    }

    private fun runOnMainThreadBlocking(block: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching(block).onFailure {
                Log.i("Failed: Cleanup WeType window state for hot reload")
                Log.i(it)
            }.isSuccess
        }

        val completed = CountDownLatch(1)
        var failure: Throwable? = null
        if (!Handler(Looper.getMainLooper()).post {
                try {
                    block()
                } catch (error: Throwable) {
                    failure = error
                } finally {
                    completed.countDown()
                }
            }
        ) {
            return false
        }
        val finished = runCatching { completed.await(2, TimeUnit.SECONDS) }.getOrDefault(false)
        failure?.let {
            Log.i("Failed: Cleanup WeType window state for hot reload")
            Log.i(it)
        }
        return finished && failure == null
    }
}
