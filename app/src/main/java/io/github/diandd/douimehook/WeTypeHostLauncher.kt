package io.github.diandd.douimehook

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import io.github.diandd.douimehook.xposed.Log
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private class SettingsDialog(context: Context) : ComponentDialog(context, R.style.Theme_WeTypeHook_HostDialog) {
    val previewSession = mutableIntStateOf(0)
}

private val activeHostDialogs = WeakHashMap<Activity, SettingsDialog>()
private val moduleResourcesCache = HashMap<String, Resources>()

object WeTypeHostLauncher {
    fun show(activity: Activity) {
        activeHostDialogs[activity]?.takeIf { it.isShowing }?.let {
            it.previewSession.intValue++
            return
        }

        val moduleContext = runCatching {
            activity.createPackageContext(
                MODULE_PACKAGE_NAME,
                Context.CONTEXT_IGNORE_SECURITY or Context.CONTEXT_INCLUDE_CODE
            )
        }.getOrElse { error ->
            // An embedded module may have no separately visible package.
            createEmbeddedModuleContext(activity) ?: run {
                Log.e("Failed:Create module context for WeType host dialog")
                Log.i(error)
                return
            }
        }

        val dialog = SettingsDialog(ModuleHostContext(activity, moduleContext)).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(false)
            // Compose owns the list and dialog IME insets. Do not pan the entire host window.
            window?.let {
                it.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                WindowCompat.setDecorFitsSystemWindows(it, false)
                it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            }
            setOnDismissListener {
                activeHostDialogs.remove(activity)
            }
        }
        activeHostDialogs[activity] = dialog
        val windowBackgroundColor = resolveWindowBackgroundColor(dialog.context)

        val composeView = ComposeView(dialog.context).apply {
            setBackgroundColor(windowBackgroundColor)
            setContent {
                WeTypeSettingsApp(
                    settingsContext = activity,
                    window = dialog.window,
                    previewSession = dialog.previewSession.intValue
                )
            }
        }
        dialog.setContentView(
            composeView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        dialog.show()
        dialog.window?.apply {
            decorView.setPadding(0, 0, 0, 0)
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = windowBackgroundColor
            setBackgroundDrawable(ColorDrawable(windowBackgroundColor))
        }
    }

    fun prepareForHotReload(): Boolean {
        val cleaned = runOnMainThreadBlocking {
            val dialogs = synchronized(activeHostDialogs) {
                activeHostDialogs.values.toList().also { activeHostDialogs.clear() }
            }
            dialogs.forEach { dialog ->
                dialog.setOnDismissListener(null)
                if (dialog.isShowing) dialog.dismiss()
            }
        }
        if (cleaned) {
            synchronized(moduleResourcesCache) {
                moduleResourcesCache.clear()
            }
        }
        return cleaned
    }

    private fun createEmbeddedModuleContext(activity: Activity): Context? {
        val moduleApkPath = ModuleRuntime.resolveModuleApkPath()
        if (moduleApkPath == null) {
            Log.e("Failed:Resolve module apk path for embedded WeType host dialog")
            return null
        }
        val moduleResources = runCatching {
            val host = activity.resources
            synchronized(moduleResourcesCache) {
                // Manually created Resources do not receive Android's configuration
                // updates. Reuse them only for the same theme, locale and display.
                val cached = moduleResourcesCache[moduleApkPath]
                if (cached != null && cached.configuration == host.configuration) {
                    return@synchronized cached
                }
                val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
                val addAssetPath = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
                check(addAssetPath.invoke(assets, moduleApkPath) as Int != 0) {
                    "Failed to add embedded module asset path: $moduleApkPath"
                }
                Resources(assets, host.displayMetrics, Configuration(host.configuration)).also {
                    moduleResourcesCache[moduleApkPath] = it
                }
            }
        }.getOrElse {
            Log.e("Failed:Create embedded module resources for WeType host dialog")
            Log.i(it)
            return null
        }
        return EmbeddedModuleContext(activity, moduleResources)
    }
}

private fun runOnMainThreadBlocking(block: () -> Unit): Boolean {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        return runCatching(block).onFailure {
            Log.e("Failed:Cleanup WeType host dialog for hot reload")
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
        Log.e("Failed:Cleanup WeType host dialog for hot reload")
        Log.i(it)
    }
    return finished && failure == null
}

private fun resolveWindowBackgroundColor(context: Context): Int {
    val isDarkMode =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    return if (isDarkMode) Color.BLACK else Color.parseColor("#F7F7F7")
}

private class ModuleHostContext(
    baseContext: Context,
    private val moduleContext: Context
) : ContextThemeWrapper(baseContext, 0) {
    private val hostApplicationContext = baseContext.applicationContext ?: baseContext
    private val moduleTheme by lazy(LazyThreadSafetyMode.NONE) {
        moduleContext.resources.newTheme().apply {
            setTo(moduleContext.theme)
        }
    }

    override fun getApplicationContext(): Context {
        return hostApplicationContext
    }

    override fun getAssets(): AssetManager {
        return moduleContext.assets
    }

    override fun getResources(): Resources {
        return moduleContext.resources
    }

    override fun getTheme(): Resources.Theme {
        return moduleTheme
    }

    override fun setTheme(resid: Int) {
        moduleTheme.applyStyle(resid, true)
    }

    override fun getPackageName(): String {
        return moduleContext.packageName
    }

    override fun getApplicationInfo(): ApplicationInfo {
        return moduleContext.applicationInfo
    }

    override fun getClassLoader(): ClassLoader {
        return moduleContext.classLoader
    }
}

private class EmbeddedModuleContext(
    baseContext: Context,
    private val moduleResources: Resources
) : ContextThemeWrapper(baseContext, 0) {
    private val hostBaseContext = baseContext
    private val hostApplicationContext = baseContext.applicationContext ?: baseContext
    private val moduleTheme by lazy(LazyThreadSafetyMode.NONE) {
        moduleResources.newTheme().apply {
            setTo(baseContext.theme)
            applyStyle(android.R.style.Theme_DeviceDefault_NoActionBar, true)
        }
    }

    override fun getApplicationContext(): Context {
        return hostApplicationContext
    }

    override fun getAssets(): AssetManager {
        return moduleResources.assets
    }

    override fun getResources(): Resources {
        return moduleResources
    }

    override fun getTheme(): Resources.Theme {
        return moduleTheme
    }

    override fun setTheme(resid: Int) {
        moduleTheme.applyStyle(resid, true)
    }

    override fun getPackageName(): String {
        return MODULE_PACKAGE_NAME
    }

    override fun getApplicationInfo(): ApplicationInfo {
        return hostBaseContext.applicationInfo
    }

    override fun getClassLoader(): ClassLoader {
        return WeTypeHostLauncher::class.java.classLoader ?: hostBaseContext.classLoader
    }
}
