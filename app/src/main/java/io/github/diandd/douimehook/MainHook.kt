package io.github.diandd.douimehook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.PopupWindow
import io.github.diandd.douimehook.wetype.hook.WeTypeThemeMode
import io.github.diandd.douimehook.wetype.hook.WeTypeWindowHooks
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.HookEnvironment
import io.github.diandd.douimehook.xposed.Log
import io.github.diandd.douimehook.xposed.findMethod
import io.github.diandd.douimehook.xposed.getObjectAs
import io.github.diandd.douimehook.xposed.getStaticObject
import io.github.diandd.douimehook.xposed.hookAfter
import io.github.diandd.douimehook.xposed.hookBefore
import io.github.diandd.douimehook.xposed.hookReplace
import io.github.diandd.douimehook.xposed.hookReturnConstant
import io.github.diandd.douimehook.xposed.invokeMethodAs
import io.github.diandd.douimehook.xposed.invokeStaticMethodAuto
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.xposed.putStaticObject
import io.github.diandd.douimehook.xposed.sameAs
import dalvik.system.BaseDexClassLoader
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.diandd.douimehook.wetype.hook.DoubaoKeyboard
import io.github.diandd.douimehook.wetype.hook.DoubaoKeySounds
import io.github.diandd.douimehook.wetype.hook.DoubaoViews
import io.github.diandd.douimehook.wetype.hook.DoubaoMiuiButtons
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "miuiime"
private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
private const val DOUBAO_IME_ROOT = "com.bytedance.android.input.keyboard.areacontrol.InputViewRoot"
private const val MIUI_INPUT_PROVIDER = "com.miui.provider.InputProvider"
private const val INPUT_METHOD_BOTTOM_MANAGER = "com.miui.inputmethod.InputMethodBottomManager"
private const val ABOUT_FRAGMENT = "com.bytedance.android.input.fragment.settings.AboutFragment"
private const val ABOUT_LOGO_TAG_KEY = 0x4D495549
private const val TRANSPARENT_BOTTOM_VIEW_DARK_CONTENT = 0xFFF5F5F5.toInt()
private const val TRANSPARENT_BOTTOM_VIEW_LIGHT_CONTENT = 0xFF202020.toInt()
private const val TARGET_KIND_SYSTEM = "system"
private const val TARGET_KIND_PACKAGE = "package"
private const val TARGET_KIND_PHRASE = "phrase"
private const val STATE_TARGET_KIND = "target_kind"
private const val STATE_PACKAGE_NAME = "package_name"
private const val STATE_SOURCE_DIR = "source_dir"
private const val STATE_TARGETS = "targets"

class MainHook : XposedModule() {
    private val installedHookTokens = ConcurrentHashMap.newKeySet<String>()
    private val imeInputFramesByDecor = WeakHashMap<View, WeakReference<ViewGroup>>()
    private val miuiBottomInsetCompensations = WeakHashMap<ViewGroup, MiuiBottomInsetCompensation>()
    private val adjustedImeContentViews = WeakHashMap<ViewGroup, WeakReference<View>>()
    private val miuiButtons = WeakHashMap<ViewGroup, DoubaoMiuiButtons>()
    private val miuiBottomFrameViews = WeakHashMap<
        ViewGroup,
        Triple<WeakReference<ViewGroup>, WeakReference<View>, WeakReference<View>>
    >()
    private var navBarColor: Int? = null
    private var bottomViewSourceColor: Int? = null
    private var modulePath: String? = null
    private var moduleAssetManager: AssetManager? = null
    private var assetManagerAddAssetPathMethod: Method? = null
    private var viewListenerInfoField: Field? = null
    private var onClickListenerField: Field? = null
    private val originalAboutLogoStates = WeakHashMap<View, AboutLogoState>()

    private val activeTargets = LinkedHashMap<String, ActiveTarget>()

    private data class ActiveTarget(
        val kind: String,
        val packageName: String? = null,
        val sourceDir: String? = null
    )

    private data class AboutLogoState(
        val clickListener: View.OnClickListener?,
        val isClickable: Boolean
    )

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        HookEnvironment.attach(this, null, TAG)
        modulePath = moduleApplicationInfo.sourceDir
        ModuleRuntime.updateModuleApkPath(modulePath)
        Log.i(
            "Loaded in ${param.processName}: $frameworkName $frameworkVersion " +
                "($frameworkVersionCode), API $apiVersion, properties=0x${frameworkProperties.toString(16)}"
        )

    }

    override fun onPackageReady(param: PackageReadyParam) {
        val packageName = param.packageName
        if (!param.isFirstPackage || packageName != DOUBAO_PACKAGE) return
        val process = android.app.Application.getProcessName()
        if (process != DOUBAO_PACKAGE && process != "$DOUBAO_PACKAGE:Setting") return
        HookEnvironment.updateClassLoader(param.classLoader)
        val isMiuiImeSupport = PropertyUtils["ro.miui.support_miui_ime_bottom", "0"] == "1"
        recordActiveTarget(ActiveTarget(TARGET_KIND_PACKAGE, packageName))
        startHook(packageName, param.classLoader, isMiuiImeSupport)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        param.setSavedInstanceState(activeTargetsBundle())
        HookEnvironment.prepareForHotReload()

        val hostClean = WeTypeHostLauncher.prepareForHotReload()
        val windowClean = WeTypeWindowHooks.prepareForHotReload()
        val resourcesClean = runOnMainThreadBlocking {
            DoubaoViews.release()
        }
        val mainClean = cleanupExternalState()
        if (!hostClean || !windowClean || !resourcesClean || !mainClean) {
            Log.e("Reject hot reload because target-process callbacks could not be fully cleaned")
            return false
        }
        WeTypeSettings.prepareForHotReload()
        Log.i("Old generation is ready for hot reload")
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        HookEnvironment.attach(this, null, TAG)
        modulePath = moduleApplicationInfo.sourceDir
        ModuleRuntime.updateModuleApkPath(modulePath)
        val targets = (param.savedInstanceState as? Bundle).toActiveTargets()
        synchronized(activeTargets) {
            activeTargets.clear()
            targets.forEach(::recordActiveTargetLocked)
        }
        if (targets.isEmpty()) {
            Log.i("Hot reload has no active target state; remove old hooks")
            HookEnvironment.finishHotReload(param.oldHookHandles)
            return
        }

        val isMiuiImeSupport = PropertyUtils["ro.miui.support_miui_ime_bottom", "0"] == "1"
        val bottomManagersToReconcile = LinkedHashSet<Class<*>>()
        val packageNamesToReconcile = LinkedHashSet<String>()
        targets.forEach { target ->
            val classLoader = resolveHotReloadClassLoader(target, param.oldHookHandles)
            HookEnvironment.updateClassLoader(classLoader)
            when (target.kind) {
                TARGET_KIND_PACKAGE -> target.packageName?.let { packageName ->
                    startHook(packageName, classLoader, isMiuiImeSupport)
                    bottomManagersToReconcile += reinstallDynamicBottomManagerHooks(
                        param.oldHookHandles,
                        packageName
                    )
                    packageNamesToReconcile += packageName
                }
            }
        }
        HookEnvironment.finishHotReload(param.oldHookHandles)
        runOnMainThreadBlocking {
            bottomManagersToReconcile.forEach(::reconcileCurrentImeFrame)
        }
        if (DOUBAO_PACKAGE in packageNamesToReconcile) reconcileCurrentWeTypeUiAfterHotReload()
        Log.i("Hot reload completed for ${targets.joinToString { it.packageName ?: it.kind }}")
    }

    private fun startHook(
        packageName: String,
        classLoader: ClassLoader,
        isMiuiImeSupport: Boolean
    ) {
        if (packageName != DOUBAO_PACKAGE) return
        installDoubaoWhenReady(packageName)
        if (!isMiuiImeSupport || android.app.Application.getProcessName() != DOUBAO_PACKAGE) return
        HookEnvironment.withHookScope("miui.base") {
            installBaseImeHooks(true)
        }

        HookEnvironment.withHookScope("miui.delete-unsupported") {
            hookDeleteNotSupportIme(
                "android.inputmethodservice.InputMethodServiceInjector\$MiuiSwitchInputMethodListener",
                classLoader
            )
        }

        HookEnvironment.withHookScope("miui.dynamic-loader") {
            hookInputMethodModuleManager(packageName)
        }

        Log.i("Hook MIUI IME Done!")
    }

    private fun installDoubaoWhenReady(sourcePackage: String) {
        fun install(context: Context) {
            if (context.packageName != sourcePackage) return
            if (!installedHookTokens.add("doubao.application-ready")) return
            HookEnvironment.updateClassLoader(context.classLoader)
            if (android.app.Application.getProcessName() == "$sourcePackage:Setting") {
                runCatching { WeTypeSettings.migrateDoubaoColors(context) }.onFailure { Log.e(it) }
            }
            runCatching { WeTypeSettings.ensureHostSnapshot(context) }.onFailure { Log.e(it) }
            WeTypeThemeMode.install()
            WeTypeThemeMode.syncSystem(context.resources.configuration)
            notifyActivationHeartbeat(context, sourcePackage)
            installDoubaoHooks(context, sourcePackage)
            Log.i("Success: Hook Doubao with attached application class loader")
        }
        val application = runCatching {
            Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication")
                .apply { isAccessible = true }
                .invoke(null) as? Context
        }.getOrNull()
        if (application != null) {
            // Hot reload does not replay Application.attach.
            install(application)
            return
        }
        HookEnvironment.withHookScope("doubao.application-ready") {
            findMethod("android.app.Application") {
                name == "attach" && parameterTypes.sameAs(Context::class.java)
            }.hookAfter { param ->
                val context = param.thisObject as? Context ?: return@hookAfter
                install(context)
            }
        }
    }

    private fun installDoubaoHooks(context: Context, sourcePackage: String) {
        fun install(part: String, action: () -> Unit) {
            runCatching { HookEnvironment.withHookScope("doubao.$part", action) }
                .onFailure { Log.e("Doubao: hook registration failed for $part"); Log.e(it) }
        }
        when (android.app.Application.getProcessName()) {
            "$sourcePackage:Setting" -> {
                install("intent-entry", ::hookWeTypeIntentEntry)
                install("activity-result", ::hookWeTypeActivityResultEntry)
                install("about-entry", ::hookWeTypeAboutLogoEntry)
            }
            sourcePackage -> {
                install("activation") { hookActivationHeartbeat(sourcePackage) }
                install("keyboard") {
                    DoubaoKeyboard.prepare(context)
                    DoubaoKeyboard.install(::getModuleAssetManager)
                }
                install("key-sounds") { DoubaoKeySounds.install(context, getModuleAssetManager()) }
                install("views", DoubaoViews::install)
                install("window", WeTypeWindowHooks::hookWindowBlur)
            }
        }
    }

    private fun installBaseImeHooks(forceTransparentBottomView: Boolean) {
        val injectorClass = loadClassOrNull("android.inputmethodservice.InputMethodServiceInjector")
            ?: loadClassOrNull("android.inputmethodservice.InputMethodServiceStubImpl")
        injectorClass?.let { clazz ->
            hookSIsImeSupport(clazz)
            hookIsXiaoAiEnable(clazz)
            setPhraseBgColor(clazz, forceTransparentBottomView)
            if (forceTransparentBottomView) WeTypeWindowHooks.refreshMiuiButtons = { customizeBottomViewColor(clazz, true) }
        } ?: Log.e("Failed:Class not found: InputMethodServiceInjector")
    }

    private fun hookInputMethodModuleManager(packageName: String) {
        runCatching {
            findMethod("android.inputmethodservice.InputMethodModuleManager") {
                name == "loadDex" && parameterTypes.sameAs(ClassLoader::class.java, String::class.java)
            }.hookBefore { param ->
                runCatching {
                    val targetClassLoader = param[0] as? ClassLoader ?: return@runCatching
                    val dexPath = param[1] as? String ?: return@runCatching
                    if (targetClassLoader !is BaseDexClassLoader) return@runCatching

                    if (!isBottomManagerLoaded(targetClassLoader)) {
                        targetClassLoader.invokeMethodAs<Any?>("addDexPath", dexPath)
                    }
                    HookEnvironment.withHookScope("miui.dynamic-bottom") {
                        installBottomManagerHooks(targetClassLoader, packageName)
                    }
                    param.result = null
                }.onFailure {
                    Log.e("Failed:Handle InputMethodModuleManager.loadDex")
                    Log.i(it)
                }
            }
        }.onFailure {
            Log.e("Failed:Hook InputMethodModuleManager.loadDex")
            Log.i(it)
        }
    }

    private fun isBottomManagerLoaded(classLoader: ClassLoader): Boolean =
        runCatching {
            Class.forName(INPUT_METHOD_BOTTOM_MANAGER, true, classLoader)
        }.isSuccess

    private fun installBottomManagerHooks(classLoader: ClassLoader, packageName: String) {
        val isNonCustomize = packageName == DOUBAO_PACKAGE
        hookDeleteNotSupportIme(
            "$INPUT_METHOD_BOTTOM_MANAGER\$MiuiSwitchInputMethodListener",
            classLoader
        )
        val bottomManagerClass = loadClassOrNull(INPUT_METHOD_BOTTOM_MANAGER, classLoader) ?: run {
            Log.e("Failed:Class not found: $INPUT_METHOD_BOTTOM_MANAGER")
            return
        }

        if (isNonCustomize) {
            hookSIsImeSupport(bottomManagerClass)
            hookIsXiaoAiEnable(bottomManagerClass)
            hookMiuiBottomInsetCompatibility(bottomManagerClass)
        }
        hookSupportImeList(bottomManagerClass)
        if (packageName == DOUBAO_PACKAGE) hookMiuiClipboardMaterial(bottomManagerClass)
    }

    private fun hookMiuiClipboardMaterial(clazz: Class<*>) {
        val token = classHookToken("clipboardMaterial", clazz)
        if (!installedHookTokens.add(token)) return
        runCatching {
            val enabled = clazz.getDeclaredMethod("isHyperMaterialEnabled")
            val popup = clazz.getDeclaredField("sClipboardWindow")
            val inputAreaHidden = popup.type.getDeclaredField("mInputAreaHidden")
            if (inputAreaHidden.type != Boolean::class.javaPrimitiveType ||
                enabled.returnType != Boolean::class.javaPrimitiveType ||
                !Modifier.isStatic(enabled.modifiers) || !Modifier.isStatic(popup.modifiers) ||
                !PopupWindow::class.java.isAssignableFrom(popup.type)
            ) return@runCatching
            popup.isAccessible = true
            inputAreaHidden.isAccessible = true
            enabled.hookReturnConstant(true)
            var previousWindow = WeakReference<PopupWindow>(null)
            WeTypeWindowHooks.setMiuiClipboardVisibilityProvider {
                val window = (popup.get(null) as? PopupWindow)?.also {
                    if (previousWindow.get() !== it) previousWindow = WeakReference(it)
                } ?: previousWindow.get()
                // Native dismissal restores the input area after its exit transition.
                // Bottom-view recreation may clear the static reference before that.
                val active = window != null && (window.isShowing || inputAreaHidden.getBoolean(window))
                if (!active) previousWindow.clear()
                active
            }
        }.onFailure {
            installedHookTokens.remove(token)
            Log.i("Failed:Hook MIUI clipboard material")
            Log.i(it)
        }
    }

    private fun hookMiuiBottomInsetCompatibility(clazz: Class<*>) {
        val token = classHookToken("miuiBottomInsetCompatibility", clazz)
        if (!installedHookTokens.add(token)) return

        val hookInstalled = runCatching {
            clazz.findMethod {
                name == "addMiuiBottomView" &&
                    Modifier.isStatic(modifiers) &&
                    parameterTypes.size >= 6 &&
                    Context::class.java.isAssignableFrom(parameterTypes[0]) &&
                    LayoutInflater::class.java.isAssignableFrom(parameterTypes[1]) &&
                    ViewGroup::class.java.isAssignableFrom(parameterTypes[2]) &&
                    ViewGroup::class.java.isAssignableFrom(parameterTypes[3]) &&
                    View::class.java.isAssignableFrom(parameterTypes[4]) &&
                    View::class.java.isAssignableFrom(parameterTypes[5])
            }.hookAfter { param ->
                val fullscreenArea = param.argumentOrNull(2) as? ViewGroup ?: return@hookAfter
                val inputFrame = param.argumentOrNull(3) as? ViewGroup ?: return@hookAfter
                val rootView = param.argumentOrNull(4) as? View ?: return@hookAfter
                val bottomArea = param.argumentOrNull(5) as? View ?: return@hookAfter
                registerMiuiBottomFrame(fullscreenArea, inputFrame, rootView, bottomArea)
            }
            true
        }.onFailure {
            installedHookTokens.remove(token)
            Log.i("Failed:Hook MIUI bottom inset compatibility")
            Log.i(it)
        }.getOrDefault(false)
        if (!hookInstalled) return
        hookImeRootMeasurement()

        clazz.declaredMethods
            .filter { it.name == "onWindowShown" || it.name == "changeViewForMiuiBottom" }
            .forEach { method ->
                runCatching {
                    method.isAccessible = true
                    method.hookAfter {
                        reconcileCurrentImeFrame(clazz)
                    }
                }.onFailure {
                    Log.i("Failed:Hook MIUI bottom inset lifecycle method ${method.name}")
                    Log.i(it)
                }
            }
    }

    private fun registerMiuiBottomFrame(
        fullscreenArea: ViewGroup,
        inputFrame: ViewGroup,
        rootView: View,
        bottomArea: View
    ) {
        miuiBottomFrameViews[inputFrame]?.let { previous ->
            if (previous.first.get() !== fullscreenArea) {
                restoreMiuiBottomFrame(inputFrame, previous.first.get())
            }
        }
        if (miuiBottomFrameViews[inputFrame]?.third?.get() !== bottomArea) {
            miuiButtons.remove(inputFrame)?.release()
            if (bottomArea is ViewGroup && inputFrame.context.packageName == DOUBAO_PACKAGE) {
                val frame = WeakReference(inputFrame)
                val alignment = DoubaoMiuiButtons(bottomArea) {
                    val current = frame.get()
                    current != null && (current.visibility == View.VISIBLE ||
                        current.visibility == View.INVISIBLE && WeTypeWindowHooks.isMiuiClipboardActive()) &&
                        resolveInsetContent(current) != null
                }
                miuiButtons[inputFrame] = alignment
                alignment.bind()
            }
        }
        miuiBottomFrameViews[inputFrame] = Triple(
            WeakReference(fullscreenArea),
            WeakReference(rootView),
            WeakReference(bottomArea)
        )
        imeInputFramesByDecor[rootView.rootView] = WeakReference(inputFrame)
    }

    private fun hookImeRootMeasurement() {
        val token = "miuiBottomRootMeasurement"
        if (!installedHookTokens.add(token)) return
        runCatching {
            // The host legitimately rebuilds its layout during lifecycle and inset
            // dispatch. Release our values before those callbacks, retaining any
            // conflict decision for this frame. Only unexpected writes between
            // measurements should make the compensation yield permanently.
            InputMethodService::class.java.declaredMethods.filter {
                it.name == "showWindow" || it.name == "hideWindow" ||
                    it.name == "doStartInput" || it.name == "updateFullscreenMode"
            }.forEach { method ->
                method.isAccessible = true
                method.hookBefore { param ->
                    val inputFrame = param.thisObject?.getObjectAs<ViewGroup>("mInputFrame")
                        ?: return@hookBefore
                    restoreMiuiBottomFrame(inputFrame, miuiBottomFrameViews[inputFrame]?.first?.get())
                }
            }
            // Intercept the window root once per dispatch instead of every child View.
            findMethod("android.view.ViewRootImpl") {
                name == "dispatchApplyInsets" && parameterTypes.sameAs(View::class.java)
            }.hookBefore { param ->
                val decorView = param.argumentOrNull(0) as? View ?: return@hookBefore
                val inputFrame = imeInputFramesByDecor[decorView]?.get() ?: return@hookBefore
                restoreMiuiBottomFrame(inputFrame, miuiBottomFrameViews[inputFrame]?.first?.get())
            }
            val measure = findMethod("com.android.internal.policy.DecorView") {
                name == "onMeasure" && parameterTypes.sameAs(Int::class.java, Int::class.java)
            }
            measure.hookBefore { param ->
                val inputFrame = imeInputFramesByDecor[param.thisObject]?.get() ?: return@hookBefore
                // Normalize before the window measures either sibling. Doing this after
                // layout exposes an unadjusted IME height until the next traversal.
                // One window-level hook also avoids intercepting each child measurement.
                reconcileMiuiBottomFrame(inputFrame)
            }
        }.onFailure {
            installedHookTokens.remove(token)
            Log.e("Failed:Hook MIUI input root measurement")
            Log.i(it)
        }
    }

    private fun reconcileCurrentImeFrame(clazz: Class<*>) {
        val helper = runCatching { clazz.getStaticObject("sBottomViewHelper") }.getOrNull()
        val currentInputFrame = helper?.getObjectAs<ViewGroup>("mInputFrame")
        if (currentInputFrame != null) {
            // MIUI can replace the bottom row without replacing the input frame.
            val bottomArea = runCatching { helper.getObjectAs<View>("mMiuiBottomArea") }.getOrNull()
            if (bottomArea != null && miuiBottomFrameViews[currentInputFrame]?.third?.get() !== bottomArea) {
                val fullscreenArea = helper.getObjectAs<ViewGroup>("mFullscreenArea")
                val rootView = helper.getObjectAs<View>("mRootView")
                if (fullscreenArea != null && rootView != null) {
                    registerMiuiBottomFrame(fullscreenArea, currentInputFrame, rootView, bottomArea)
                }
            }
        }
        val inputFrames = currentInputFrame?.let(::listOf)
            ?: miuiBottomFrameViews.keys.toList()
        inputFrames.forEach { inputFrame ->
            reconcileMiuiBottomFrame(inputFrame)
            miuiButtons[inputFrame]?.onGlobalLayout()
        }
    }

    // Doubao 1.5.11 writes navigation padding to keyboard_whole, inside the
    // constraint layout. This measurement is independent of the MIUI button
    // alignment. Never resize the user-controlled lift or drag rows.
    private fun resolveInsetContent(inputFrame: ViewGroup): View? {
        if (inputFrame.context.packageName != DOUBAO_PACKAGE) return null
        val board = DoubaoViews.find(inputFrame, "keyboard_whole") ?: return null
        var ancestor: View? = board
        while (ancestor != null && ancestor !== inputFrame) {
            if (ancestor.visibility != View.VISIBLE || DoubaoViews.isFloating(ancestor)) return null
            if (ancestor.javaClass.name == DOUBAO_IME_ROOT) return board
            ancestor = ancestor.parent as? View
        }
        return null
    }

    private fun reconcileMiuiBottomFrame(inputFrame: ViewGroup) {
        val frameViews = miuiBottomFrameViews[inputFrame] ?: return
        val fullscreenArea = frameViews.first.get() ?: return
        val rootView = frameViews.second.get() ?: return
        val bottomArea = frameViews.third.get() ?: return
        val contentView = resolveInsetContent(inputFrame)
        val navigationInset = rootView.rootWindowInsets
            ?.getInsets(WindowInsets.Type.navigationBars())
            ?.bottom

        val adjustedContentReference = adjustedImeContentViews[inputFrame]
        val adjustedContentView = adjustedContentReference?.get()
        if (adjustedContentReference != null && adjustedContentView !== contentView) {
            restoreMiuiBottomFrame(inputFrame, fullscreenArea)
        }
        val compensation = miuiBottomInsetCompensations.getOrPut(inputFrame) {
            MiuiBottomInsetCompensation()
        }
        val frameParams = inputFrame.layoutParams as? LinearLayout.LayoutParams
        val update = compensation.reconcile(
            eligible = contentView != null && navigationInset != null &&
                bottomArea.height >= navigationInset && supportsBottomInsetCompensation(
                    rootView, fullscreenArea, inputFrame, bottomArea
                ),
            navigationInset = navigationInset,
            paddingBottom = contentView?.paddingBottom,
            spacerLayout = fullscreenSpacerLayout(fullscreenArea),
            // Full-height frames such as Gboard already own the remaining space.
            useFlexibleSpacer = frameParams?.height == ViewGroup.LayoutParams.WRAP_CONTENT &&
                frameParams.weight == 0f
        )
        applyMiuiBottomInsetUpdate(update, contentView, fullscreenArea)
        if (compensation.hasAdjustedPadding && contentView != null) {
            if (adjustedContentView !== contentView) {
                adjustedImeContentViews[inputFrame] = WeakReference(contentView)
            }
        } else {
            adjustedImeContentViews.remove(inputFrame)
        }
    }

    private fun fullscreenSpacerLayout(fullscreenArea: ViewGroup?): MiuiFullscreenSpacerLayout? =
        (fullscreenArea?.layoutParams as? LinearLayout.LayoutParams)?.let {
            MiuiFullscreenSpacerLayout(it.height, it.weight)
        }

    private fun applyMiuiBottomInsetUpdate(
        update: MiuiBottomInsetUpdate,
        contentView: View?,
        fullscreenArea: ViewGroup?
    ) {
        update.paddingBottom?.let { paddingBottom ->
            if (contentView != null && contentView.paddingBottom != paddingBottom) {
                contentView.setPadding(
                    contentView.paddingLeft,
                    contentView.paddingTop,
                    contentView.paddingRight,
                    paddingBottom
                )
            }
        }
        update.spacerLayout?.let { layout ->
            val params = fullscreenArea?.layoutParams as? LinearLayout.LayoutParams ?: return@let
            if (params.height != layout.height || params.weight != layout.weight) {
                params.height = layout.height
                params.weight = layout.weight
                fullscreenArea.layoutParams = params
            }
        }
    }

    private fun restoreMiuiBottomFrame(inputFrame: ViewGroup, fullscreenArea: ViewGroup?) {
        val contentView = adjustedImeContentViews.remove(inputFrame)?.get()
        val update = miuiBottomInsetCompensations[inputFrame]?.release(
            contentView?.paddingBottom, fullscreenSpacerLayout(fullscreenArea)
        ) ?: return
        applyMiuiBottomInsetUpdate(update, contentView, fullscreenArea)
    }

    private fun supportsBottomInsetCompensation(
        rootView: View,
        fullscreenArea: ViewGroup,
        inputFrame: ViewGroup,
        bottomArea: View
    ): Boolean {
        // In particular, isShown is false while the IME is preparing its first frame.
        if (rootView !is LinearLayout || rootView.orientation != LinearLayout.VERTICAL ||
            fullscreenArea.parent !== rootView || inputFrame.parent !== rootView ||
            bottomArea.parent !== rootView || fullscreenArea.visibility != View.INVISIBLE ||
            (inputFrame.visibility != View.VISIBLE &&
                !(inputFrame.visibility == View.INVISIBLE && WeTypeWindowHooks.isMiuiClipboardActive())) ||
            bottomArea.visibility != View.VISIBLE ||
            fullscreenArea.layoutParams !is LinearLayout.LayoutParams ||
            inputFrame.paddingBottom != 0
        ) return false
        val frameParams = inputFrame.layoutParams as? LinearLayout.LayoutParams ?: return false
        val bottomParams = bottomArea.layoutParams as? LinearLayout.LayoutParams ?: return false
        val wrapsContent = frameParams.height == ViewGroup.LayoutParams.WRAP_CONTENT && frameParams.weight == 0f
        val fillsAvailableSpace = frameParams.height == 0 && frameParams.weight > 0f ||
            frameParams.height == ViewGroup.LayoutParams.MATCH_PARENT && frameParams.weight == 0f
        return (wrapsContent || fillsAvailableSpace) &&
            bottomParams.height != 0 && bottomParams.weight == 0f
    }

    private fun hookSupportImeList(clazz: Class<*>) {
        val token = classHookToken("getSupportIme", clazz)
        if (!installedHookTokens.add(token)) return

        runCatching {
            clazz.getDeclaredMethod("getSupportIme").apply {
                isAccessible = true
            }.hookReplace { _ ->
                val bottomViewHelper = clazz.getStaticObject("sBottomViewHelper") ?: return@hookReplace null
                bottomViewHelper.getObjectAs<InputMethodManager>("mImm")?.enabledInputMethodList
            }
        }.onFailure {
            installedHookTokens.remove(token)
            Log.e("Failed:Hook method getSupportIme")
            Log.i(it)
        }
    }

    private fun hookActivationHeartbeat(sourcePackage: String) {
        findMethod("$DOUBAO_PACKAGE.ImeService") {
            name == "onStartInputView" && parameterTypes.size == 2
        }.hookBefore { param ->
            val service = param.thisObject as? InputMethodService ?: return@hookBefore
            if (service.packageName != sourcePackage) return@hookBefore
            WeTypeThemeMode.syncSystem(service.resources.configuration)
            WeTypeSettings.ensureHostSnapshot(service)
            DoubaoKeySounds.refresh()
            notifyActivationHeartbeat(service, sourcePackage)
        }
    }

    private fun notifyActivationHeartbeat(context: Context, sourcePackage: String) {
        ModuleActivationTracker.notifyActivationFromHook(
            context = context,
            sourcePackage = sourcePackage,
            sourceProcess = runCatching {
                android.app.Application.getProcessName()
            }.getOrNull()
        )
    }

    private var pendingUntil = 0L
    private val launcher = "$DOUBAO_PACKAGE.activity.LauncherActivity"
    private val settings = "$DOUBAO_PACKAGE.activity.SettingsActivityNext"

    // The launcher may finish in onCreate and discard extras when forwarding to settings.
    private fun requestSettings(activity: Activity, intent: Intent?) {
        if (activity.packageName != DOUBAO_PACKAGE) return
        if (intent?.getBooleanExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS, false) != true) return
        intent.removeExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS)
        pendingUntil = android.os.SystemClock.uptimeMillis() + 15000
    }

    private fun showPending(activity: Activity) {
        if (pendingUntil <= android.os.SystemClock.uptimeMillis()) return
        if (activity.javaClass.name != launcher && activity.javaClass.name != settings) return
        val decor = activity.window?.decorView ?: return
        HookEnvironment.postTracked(decor) {
            if (!activity.isDestroyed && !activity.isFinishing && decor.isAttachedToWindow &&
                pendingUntil > android.os.SystemClock.uptimeMillis() &&
                (activity.javaClass.name == settings || activity.hasWindowFocus())) {
                pendingUntil = 0
                WeTypeHostLauncher.show(activity)
            }
        }
    }

    private fun hookWeTypeIntentEntry() {
        findMethod("android.app.Activity") {
            name == "onCreate" && parameterTypes.sameAs(Bundle::class.java)
        }.hookBefore { param ->
            val activity = param.thisObject as Activity
            requestSettings(activity, activity.intent)
        }
        findMethod("android.app.Activity") {
            name == "onNewIntent" && parameterTypes.sameAs(Intent::class.java)
        }.hookAfter { param ->
            val activity = param.thisObject as Activity
            requestSettings(activity, param[0] as? Intent)
            showPending(activity)
        }
        findMethod("android.app.Activity") {
            name == "onResume" && parameterCount == 0
        }.hookAfter { param ->
            val activity = param.thisObject as Activity
            requestSettings(activity, activity.intent)
            showPending(activity)
        }
        findMethod("android.app.Activity") {
            name == "onWindowFocusChanged" && parameterCount == 1
        }.hookAfter { param ->
            if (param[0] == true) showPending(param.thisObject as Activity)
        }
    }

    private fun hookWeTypeActivityResultEntry() {
        runCatching {
            findMethod("android.app.Activity") {
                name == "onActivityResult" && parameterTypes.size == 3
            }.hookAfter { param ->
                val requestCode = param.args[0] as? Int ?: return@hookAfter
                val resultCode = param.args[1] as? Int ?: return@hookAfter
                HostActivityResultBridge.dispatch(requestCode, resultCode, param.args[2] as? Intent)
            }
        }.onFailure {
            Log.e("Failed:Hook WeType activity result entry")
            Log.i(it)
        }
    }

    private fun hookWeTypeAboutLogoEntry() {
        val fragment = loadClassOrNull(ABOUT_FRAGMENT) ?: return
        // Bind to this fragment's own tree. Other screens reuse R.id.icon.
        fragment.declaredMethods.firstOrNull {
            it.name == "onCreateView" && it.parameterCount == 3
        }?.hookAfter { param ->
            val root = param.result as? View ?: return@hookAfter
            HookEnvironment.postTracked(root) { attachLogo(root) }
        }
        fragment.declaredMethods.firstOrNull {
            it.name == "onResume" && it.parameterCount == 0
        }?.hookAfter { param ->
            val root = runCatching { fragment.getMethod("getView").invoke(param.thisObject) as? View }.getOrNull()
                ?: return@hookAfter
            attachLogo(root)
        }
    }

    private fun attachLogo(root: View) {
        var owner = root.context
        while (owner is android.content.ContextWrapper && owner !is Activity) {
            val base = owner.baseContext
            if (base === owner) return
            owner = base
        }
        val activity = owner as? Activity ?: return
        hookWeTypeAboutLogoClick(activity, root)
    }

    private fun hookWeTypeAboutLogoClick(activity: Activity, root: View) {
        runCatching {
            val id = root.resources.getIdentifier("icon", "id", DOUBAO_PACKAGE)
            if (id == 0) return
            val logoView = root.findViewById<android.widget.ImageView>(id) ?: return
            if (logoView.getTag(ABOUT_LOGO_TAG_KEY) == true) return

            val originalClickListener = resolveOnClickListener(logoView)
            originalAboutLogoStates[logoView] = AboutLogoState(
                clickListener = originalClickListener,
                isClickable = logoView.isClickable
            )
            logoView.isClickable = true
            logoView.setTag(ABOUT_LOGO_TAG_KEY, true)
            logoView.setOnClickListener { view ->
                runCatching {
                    originalClickListener?.onClick(view)
                }.onFailure {
                    Log.e("Failed:Invoke original WeType about logo listener")
                    Log.i(it)
                }
                WeTypeHostLauncher.show(activity)
            }
        }.onFailure {
            Log.e("Failed:Attach WeType about logo click hook")
            Log.i(it)
        }
    }

    private fun resolveOnClickListener(view: View): View.OnClickListener? {
        return runCatching {
            val listenerInfoField = viewListenerInfoField ?: View::class.java.getDeclaredField("mListenerInfo").apply {
                isAccessible = true
            }.also { viewListenerInfoField = it }
            val listenerInfo = listenerInfoField.get(view) ?: return null
            val clickListenerField = onClickListenerField ?: listenerInfo.javaClass.getDeclaredField("mOnClickListener").apply {
                isAccessible = true
            }.also { onClickListenerField = it }
            clickListenerField.get(listenerInfo) as? View.OnClickListener
        }.getOrNull()
    }

    private fun getModuleAssetManager(): AssetManager {
        moduleAssetManager?.let { return it }
        val resolvedModulePath = ModuleRuntime.resolveModuleApkPath()
            ?: modulePath
            ?: error("Module apk path is unavailable")
        val assetManager = AssetManager::class.java.getDeclaredConstructor().newInstance()
        val addAssetPath = assetManagerAddAssetPathMethod ?: AssetManager::class.java.getMethod(
            "addAssetPath",
            String::class.java
        ).also { assetManagerAddAssetPathMethod = it }
        check(addAssetPath.invoke(assetManager, resolvedModulePath) as Int != 0) {
            "Failed to add module asset path: $resolvedModulePath"
        }
        moduleAssetManager = assetManager
        return assetManager
    }

    private fun hookSIsImeSupport(clazz: Class<*>) {
        runCatching {
            clazz.putStaticObject("sIsImeSupport", 1)
            Log.i("Success:Hook field sIsImeSupport")
        }.onFailure {
            Log.i("Failed:Hook field sIsImeSupport")
            Log.i(it)
        }
    }

    private fun hookIsXiaoAiEnable(clazz: Class<*>) {
        val token = classHookToken("isXiaoAiEnable", clazz)
        if (!installedHookTokens.add(token)) return

        runCatching {
            clazz.getMethod("isXiaoAiEnable").hookReturnConstant(false)
        }.onFailure {
            installedHookTokens.remove(token)
            Log.i("Failed:Hook method isXiaoAiEnable")
            Log.i(it)
        }
    }

    private fun setPhraseBgColor(clazz: Class<*>, forceTransparent: Boolean) {
        val token = classHookToken("phraseBgColor:${forceTransparent}", clazz)
        if (!installedHookTokens.add(token)) return

        runCatching {
            val setNavigationBarColorMethod = findMethod("com.android.internal.policy.PhoneWindow") {
                name == "setNavigationBarColor" && parameterTypes.sameAs(Int::class.java)
            }
            setNavigationBarColorMethod.hookBefore { param ->
                if (forceTransparent) {
                    bottomViewSourceColor = param[0] as? Int
                    param[0] = Color.TRANSPARENT
                }
            }
            setNavigationBarColorMethod.hookAfter { param ->
                if (forceTransparent) {
                    navBarColor = Color.TRANSPARENT
                    customizeBottomViewColor(clazz, true)
                    return@hookAfter
                }
                if (param[0] == 0) return@hookAfter

                navBarColor = param[0] as Int
                customizeBottomViewColor(clazz, false)
            }

            clazz.findMethod { name == "customizeBottomViewColor" }.hookBefore { param ->
                if (!forceTransparent) return@hookBefore
                if (param.argumentCount > 1 && param[1] is Int) {
                    param[1] = Color.TRANSPARENT
                }
                val contentColor = resolveTransparentBottomViewContentColor()
                if (param.argumentCount > 2 && param[2] is Int) {
                    param[2] = contentColor
                }
                if (param.argumentCount > 3 && param[3] is Int) {
                    param[3] = withAlpha(contentColor, 0x66)
                }
            }

            clazz.findMethod { name == "addMiuiBottomView" }.hookAfter {
                customizeBottomViewColor(clazz, forceTransparent)
            }
        }.onFailure {
            installedHookTokens.remove(token)
            Log.i("Failed to set the color of the MiuiBottomView")
            Log.i(it)
        }
    }

    private fun customizeBottomViewColor(clazz: Class<*>, forceTransparent: Boolean) {
        if (forceTransparent) {
            val contentColor = resolveTransparentBottomViewContentColor()
            clazz.invokeStaticMethodAuto(
                "customizeBottomViewColor",
                true,
                Color.TRANSPARENT,
                contentColor,
                withAlpha(contentColor, 0x66)
            )
            return
        }

        navBarColor?.let { colorValue ->
            val invertedColor = -0x1 - colorValue
            clazz.invokeStaticMethodAuto(
                "customizeBottomViewColor",
                true,
                colorValue,
                invertedColor or -0x1000000,
                invertedColor or 0x66000000
            )
        }
    }

    private fun resolveTransparentBottomViewContentColor(): Int {
        val isDarkMode = WeTypeSettings.isHostDarkMode()
        return if (isDarkMode) TRANSPARENT_BOTTOM_VIEW_DARK_CONTENT else TRANSPARENT_BOTTOM_VIEW_LIGHT_CONTENT
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(
        alpha.coerceIn(0, 255),
        Color.red(color),
        Color.green(color),
        Color.blue(color)
    )

    private fun hookDeleteNotSupportIme(className: String, classLoader: ClassLoader) {
        val token = "$className@${System.identityHashCode(classLoader)}:deleteNotSupportIme"
        if (!installedHookTokens.add(token)) return

        runCatching {
            findMethod(className, classLoader) { name == "deleteNotSupportIme" }
                .hookReturnConstant(null)
        }.onFailure {
            installedHookTokens.remove(token)
            Log.i("Failed:Hook method deleteNotSupportIme")
            Log.i(it)
        }
    }

    private fun classHookToken(hookName: String, clazz: Class<*>): String =
        "${clazz.name}@${System.identityHashCode(clazz.classLoader)}:$hookName"

    private fun ActiveTarget.toBundle(): Bundle = Bundle().apply {
        putString(STATE_TARGET_KIND, kind)
        packageName?.let { putString(STATE_PACKAGE_NAME, it) }
        sourceDir?.let { putString(STATE_SOURCE_DIR, it) }
    }

    private fun activeTargetsBundle(): Bundle = Bundle().apply {
        val targets = synchronized(activeTargets) {
            ArrayList(activeTargets.values.map { target -> target.toBundle() })
        }
        putParcelableArrayList(STATE_TARGETS, targets)
    }

    private fun Bundle?.toActiveTargets(): List<ActiveTarget> {
        if (this == null) return emptyList()
        return getParcelableArrayList<Bundle>(STATE_TARGETS)
            ?.mapNotNull { targetBundle -> targetBundle.toActiveTarget() }
            .orEmpty()
    }

    private fun recordActiveTarget(target: ActiveTarget) {
        synchronized(activeTargets) {
            recordActiveTargetLocked(target)
        }
    }

    private fun recordActiveTargetLocked(target: ActiveTarget) {
        activeTargets["${target.kind}:${target.packageName.orEmpty()}"] = target
    }

    private fun Bundle.toActiveTarget(): ActiveTarget? {
        val kind = getString(STATE_TARGET_KIND) ?: return null
        if (kind != TARGET_KIND_PACKAGE || getString(STATE_PACKAGE_NAME) != DOUBAO_PACKAGE) return null
        return ActiveTarget(
            kind = kind,
            packageName = getString(STATE_PACKAGE_NAME),
            sourceDir = getString(STATE_SOURCE_DIR)
        )
    }

    private fun resolveHotReloadClassLoader(
        target: ActiveTarget,
        oldHookHandles: List<XposedInterface.HookHandle>
    ): ClassLoader {
        if (target.kind == TARGET_KIND_PACKAGE || target.kind == TARGET_KIND_PHRASE) {
            currentApplicationClassLoader()?.let { return it }
        }
        val preferredPrefixes = when (target.kind) {
            TARGET_KIND_SYSTEM -> listOf("com.android.server.")
            TARGET_KIND_PHRASE -> listOf(MIUI_INPUT_PROVIDER)
            TARGET_KIND_PACKAGE -> listOfNotNull(
                target.packageName,
                INPUT_METHOD_BOTTOM_MANAGER
            )
            else -> emptyList()
        }
        oldHookHandles.firstNotNullOfOrNull { handle ->
            val executable = runCatching { handle.executable }.getOrNull() ?: return@firstNotNullOfOrNull null
            executable.declaringClass.classLoader?.takeIf {
                preferredPrefixes.any(executable.declaringClass.name::startsWith)
            }
        }?.let { return it }

        Thread.currentThread().contextClassLoader
            ?.takeUnless { it === MainHook::class.java.classLoader }
            ?.let { return it }
        oldHookHandles.firstNotNullOfOrNull { handle ->
            runCatching { handle.executable.declaringClass.classLoader }.getOrNull()
        }?.let { return it }
        return ClassLoader.getSystemClassLoader()
    }

    private fun currentApplicationClassLoader(): ClassLoader? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getDeclaredMethod("currentApplication")
            .apply { isAccessible = true }
            .invoke(null)
            .let { (it as? Context)?.classLoader }
    }.getOrNull()

    private fun reinstallDynamicBottomManagerHooks(
        oldHookHandles: List<XposedInterface.HookHandle>,
        packageName: String
    ): List<Class<*>> {
        val isNonCustomize = packageName == DOUBAO_PACKAGE
        val bottomManagerClasses = oldHookHandles.mapNotNull { handle ->
            val declaringClass = runCatching { handle.executable.declaringClass }.getOrNull()
                ?: return@mapNotNull null
            if (!declaringClass.name.startsWith(INPUT_METHOD_BOTTOM_MANAGER)) return@mapNotNull null
            declaringClass
        }.distinctBy { clazz -> System.identityHashCode(clazz.classLoader) }
        bottomManagerClasses.forEach { bottomManagerClass ->
            val classLoader = bottomManagerClass.classLoader ?: return@forEach
            HookEnvironment.withHookScope("miui.dynamic-bottom") {
                installBottomManagerHooks(classLoader, packageName)
            }
        }
        return if (isNonCustomize) bottomManagerClasses else emptyList()
    }

    /**
     * API 102 hot reload does not replay lifecycle callbacks for already resumed activities.
     * Reattach only the external view state that the old generation explicitly removed.
     */
    private fun reconcileCurrentWeTypeUiAfterHotReload() {
        val reconciled = runOnMainThreadBlocking {
            currentProcessActivities().forEach { activity ->
                val marker = activity.resources.getIdentifier("new_version_check", "id", DOUBAO_PACKAGE)
                if (marker != 0 && activity.findViewById<View>(marker) != null) {
                    hookWeTypeAboutLogoClick(activity, activity.window.decorView)
                }
                val intent = activity.intent ?: return@forEach
                if (!intent.getBooleanExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS, false)) {
                    return@forEach
                }
                intent.removeExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS)
                WeTypeHostLauncher.show(activity)
            }
            currentProcessInputMethodServices().forEach(
                WeTypeWindowHooks::reconcileCurrentInputMethodService
            )
            val windowViews = currentProcessWindowViews()
            DoubaoViews.reconcile(windowViews)
        }
        if (!reconciled) {
            Log.e("Failed:Reconcile current WeType UI after hot reload")
        }
    }

    private fun currentProcessWindowViews(): List<View> = runCatching {
        val windowManagerGlobalClass = Class.forName("android.view.WindowManagerGlobal")
        val windowManagerGlobal = windowManagerGlobalClass
            .getDeclaredMethod("getInstance")
            .apply { isAccessible = true }
            .invoke(null) ?: return@runCatching emptyList()
        val views = windowManagerGlobalClass
            .getDeclaredField("mViews")
            .apply { isAccessible = true }
            .get(windowManagerGlobal) as? Collection<*> ?: return@runCatching emptyList()
        views.filterIsInstance<View>()
    }.onFailure { error ->
        Log.e("Failed:Inspect current window views after hot reload")
        Log.i(error)
    }.getOrDefault(emptyList())

    private fun currentProcessInputMethodServices(): List<InputMethodService> = runCatching {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val currentActivityThread = activityThreadClass
            .getDeclaredMethod("currentActivityThread")
            .apply { isAccessible = true }
            .invoke(null) ?: return@runCatching emptyList()
        val services = activityThreadClass
            .getDeclaredField("mServices")
            .apply { isAccessible = true }
            .get(currentActivityThread) as? Map<*, *> ?: return@runCatching emptyList()
        services.values.filterIsInstance<InputMethodService>()
    }.onFailure { error ->
        Log.e("Failed:Inspect current input method services after hot reload")
        Log.i(error)
    }.getOrDefault(emptyList())

    private fun currentProcessActivities(): List<Activity> = runCatching {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val currentActivityThread = activityThreadClass
            .getDeclaredMethod("currentActivityThread")
            .apply { isAccessible = true }
            .invoke(null) ?: return@runCatching emptyList()
        val activities = activityThreadClass
            .getDeclaredField("mActivities")
            .apply { isAccessible = true }
            .get(currentActivityThread) as? Map<*, *> ?: return@runCatching emptyList()
        activities.values.mapNotNull { record ->
            record ?: return@mapNotNull null
            runCatching {
                record.javaClass.getDeclaredField("activity")
                    .apply { isAccessible = true }
                    .get(record) as? Activity
            }.getOrNull()
        }.filterNot(Activity::isFinishing)
    }.onFailure { error ->
        Log.e("Failed:Inspect current activities after hot reload")
        Log.i(error)
    }.getOrDefault(emptyList())

    private fun cleanupExternalState(): Boolean = runOnMainThreadBlocking {
        DoubaoKeySounds.release()
        DoubaoKeyboard.release()
        miuiBottomFrameViews.forEach { (inputFrame, frameViews) ->
            restoreMiuiBottomFrame(inputFrame, frameViews.first.get())
        }
        originalAboutLogoStates.forEach { (view, state) ->
            view.setOnClickListener(state.clickListener)
            view.isClickable = state.isClickable
            view.setTag(ABOUT_LOGO_TAG_KEY, null)
        }

        miuiButtons.values.toList().forEach { it.release() }
        miuiButtons.clear()
        imeInputFramesByDecor.clear()
        miuiBottomInsetCompensations.clear()
        adjustedImeContentViews.clear()
        miuiBottomFrameViews.clear()
        originalAboutLogoStates.clear()
        installedHookTokens.clear()
        navBarColor = null
        bottomViewSourceColor = null
        runCatching { moduleAssetManager?.close() }
        moduleAssetManager = null
        assetManagerAddAssetPathMethod = null
        viewListenerInfoField = null
        onClickListenerField = null
    }

    private fun runOnMainThreadBlocking(block: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching(block).onFailure {
                Log.e("Failed:Cleanup main hook state for hot reload")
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
            Log.e("Failed:Cleanup main hook state for hot reload")
            Log.i(it)
        }
        return finished && failure == null
    }
}
