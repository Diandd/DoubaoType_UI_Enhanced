package io.github.diandd.douimehook

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import android.view.Window
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.sp
import io.github.diandd.douimehook.ui.KeyboardSample
import io.github.diandd.douimehook.ui.KeyboardSampleView
import io.github.diandd.douimehook.ui.ShortcutDialog
import io.github.diandd.douimehook.ui.SwipeHintKey
import io.github.diandd.douimehook.ui.LayoutIcon
import io.github.diandd.douimehook.ui.ShortcutIcon
import io.github.diandd.douimehook.wetype.settings.SwipeAccent
import io.github.diandd.douimehook.wetype.settings.SwipeAction
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Switch
import io.github.diandd.douimehook.ui.SwipeSample
import io.github.diandd.douimehook.wetype.settings.SwipeHint
import io.github.diandd.douimehook.wetype.settings.SwipeLayout
import io.github.diandd.douimehook.wetype.settings.WideNineMode
import io.github.diandd.douimehook.wetype.settings.KeyFont
import io.github.diandd.douimehook.wetype.settings.KeyFontMode
import io.github.diandd.douimehook.wetype.graphics.KeyboardFonts
import androidx.compose.ui.res.stringArrayResource
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.popup.WindowDropdownPopup
import io.github.diandd.douimehook.ui.NumberPadOrder
import io.github.diandd.douimehook.ui.PreviewStyle
import io.github.diandd.douimehook.wetype.settings.ICON_COLOR_GROUP_ID
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.diandd.douimehook.ui.ThemeImportDialog
import io.github.diandd.douimehook.wetype.graphics.WeTypeHyperMaterial
import io.github.diandd.douimehook.wetype.graphics.SvgPathImporter
import io.github.diandd.douimehook.wetype.graphics.WeTypeGlassHighlight
import io.github.diandd.douimehook.wetype.graphics.WeTypeGlassMaterial
import io.github.diandd.douimehook.wetype.graphics.WeTypeColorOsMaterial
import io.github.diandd.douimehook.wetype.graphics.WeTypeCornerRadii
import io.github.diandd.douimehook.wetype.graphics.createWeTypeContinuousRoundedPath
import io.github.diandd.douimehook.wetype.graphics.createWeTypeContinuousRoundedShape
import io.github.diandd.douimehook.wetype.settings.DARK_KEY_COLOR_GROUP_ID
import io.github.diandd.douimehook.wetype.settings.LIGHT_KEY_COLOR_GROUP_ID
import io.github.diandd.douimehook.wetype.settings.WeTypeAppearanceColorGroups
import io.github.diandd.douimehook.wetype.settings.GlassMaterialOverrides
import io.github.diandd.douimehook.wetype.settings.GlassSliderParameter
import io.github.diandd.douimehook.wetype.settings.GlassOverrideField
import io.github.diandd.douimehook.wetype.settings.ProfileAutoSave
import io.github.diandd.douimehook.wetype.settings.ProfileHistory
import io.github.diandd.douimehook.wetype.settings.PreviewKeySize
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.wetype.settings.ThemeJson
import io.github.diandd.douimehook.wetype.settings.ThemeTransfer
import io.github.diandd.douimehook.wetype.settings.CANDIDATE_COLOR_GROUP_ID
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import io.github.diandd.douimehook.ui.ColorPalette
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ArrowRight
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Keyboard
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import io.github.diandd.douimehook.ui.DialogActions
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

const val EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS = "$MODULE_PACKAGE_NAME.extra.OPEN_WETYPE_EMBEDDED_SETTINGS"
private const val ACTIVATION_HEARTBEAT_WINDOW_MS = 4_000L
private const val ACTIVATION_KEYBOARD_RETRY_COUNT = 3
private const val ACTIVATION_KEYBOARD_RETRY_DELAY_MS = 450L

private fun ModuleActivationTracker.ActivationStatus.hasFreshHeartbeat(
    now: Long = System.currentTimeMillis()
): Boolean {
    if (!isActive || lastActivatedAt <= 0L) return false
    return now - lastActivatedAt <= ACTIVATION_HEARTBEAT_WINDOW_MS
}

class MainActivity : ComponentActivity() {
    private var hasAttemptedEmbeddedLaunch = false
    private var activationStatusListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var activationStatus by mutableStateOf(
        ModuleActivationTracker.ActivationStatus(
            isActive = false,
            sourcePackage = null,
            sourceProcess = null,
            lastActivatedAt = 0L
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activationStatus = ModuleActivationTracker.resolveStatusForUi(this)
        activationStatusListener = ModuleActivationTracker.registerStatusListener(this) { status ->
            activationStatus = status
            if (!status.hasFreshHeartbeat()) return@registerStatusListener
            runOnUiThread {
                launchEmbeddedSettingsAndFinish()
            }
        }
        setContent {
            ActivationEntryApp(
                isActive = activationStatus.hasFreshHeartbeat(),
                onOpenEmbeddedSettings = ::launchEmbeddedSettingsAndFinish
            )
        }
        launchEmbeddedSettingsIfActive()
    }

    override fun onResume() {
        super.onResume()
        activationStatus = ModuleActivationTracker.resolveStatusForUi(this)
        launchEmbeddedSettingsIfActive()
    }

    override fun onDestroy() {
        activationStatusListener?.let {
            ModuleActivationTracker.unregisterStatusListener(this, it)
            activationStatusListener = null
        }
        super.onDestroy()
    }

    private fun launchEmbeddedSettingsIfActive(): Boolean {
        if (!hasAttemptedEmbeddedLaunch && activationStatus.hasFreshHeartbeat()) {
            return launchEmbeddedSettingsAndFinish()
        }
        return false
    }

    private fun launchEmbeddedSettingsAndFinish(): Boolean {
        if (hasAttemptedEmbeddedLaunch) return false
        hasAttemptedEmbeddedLaunch = true
        val launched = openEmbeddedWeTypeSettings()
        if (launched) {
            finish()
        } else {
            hasAttemptedEmbeddedLaunch = false
        }
        return launched
    }

    private fun openEmbeddedWeTypeSettings(): Boolean {
        val launchFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        val launchIntents = listOfNotNull(
            packageManager.getLaunchIntentForPackage("com.bytedance.android.doubaoime")?.apply {
                addFlags(launchFlags)
                putExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS, true)
            },
            Intent(Intent.ACTION_MAIN).apply {
                setPackage("com.bytedance.android.doubaoime")
                addCategory(Intent.CATEGORY_LAUNCHER)
                addFlags(launchFlags)
                putExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS, true)
            },
            Intent().apply {
                component = ComponentName(
                    "com.bytedance.android.doubaoime",
                    "com.bytedance.android.doubaoime.activity.SettingsActivityNext"
                )
                addFlags(launchFlags)
                putExtra(EXTRA_OPEN_WETYPE_EMBEDDED_SETTINGS, true)
            }
        )

        for (intent in launchIntents) {
            val launched = runCatching {
                startActivity(intent)
                true
            }.getOrElse { false }
            if (launched) return true
        }

        Toast.makeText(this, "Failed to open Doubao", Toast.LENGTH_SHORT).show()
        return false
    }
}

@Composable
private fun ActivationEntryApp(
    isActive: Boolean,
    onOpenEmbeddedSettings: () -> Unit
) {
    val darkMode = isSystemInDarkTheme()
    MiuixTheme(colors = if (darkMode) darkColorScheme() else lightColorScheme()) {
        SyncSystemBars(darkMode = darkMode)
        ActivationEntryScreen(
            isActive = isActive,
            onOpenEmbeddedSettings = onOpenEmbeddedSettings
        )
    }
}

@Composable
private fun ActivationEntryScreen(
    isActive: Boolean,
    onOpenEmbeddedSettings: () -> Unit
) {
    var probeText by rememberSaveable { mutableStateOf("") }
    var isCheckingHeartbeat by rememberSaveable { mutableStateOf(!isActive) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isActive) {
        if (isActive) {
            isCheckingHeartbeat = false
            return@LaunchedEffect
        }

        isCheckingHeartbeat = true
        repeat(ACTIVATION_KEYBOARD_RETRY_COUNT) {
            delay(ACTIVATION_KEYBOARD_RETRY_DELAY_MS)
            focusRequester.requestFocus()
            keyboardController?.show()
        }
        isCheckingHeartbeat = false
    }

    val backgroundColor = if (isSystemInDarkTheme()) {
        ComposeColor.Black
    } else {
        ComposeColor(0xFFF7F7F7)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Info.toImageVector(),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier
                        .width(72.dp)
                        .height(72.dp)
                )
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = stringResource(
                        if (isActive) {
                            R.string.activation_active_title
                        } else {
                            R.string.activation_required_title
                        }
                    ),
                    style = MiuixTheme.textStyles.headline1,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        if (isActive) {
                            R.string.activation_active_summary
                        } else {
                            R.string.activation_required_summary
                        }
                    ),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.main,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp)
        ) {
            if (isActive) {
                BasicComponent(
                    title = stringResource(R.string.activation_open_embedded_settings),
                    titleColor = BasicComponentDefaults.titleColor(
                        color = MiuixTheme.colorScheme.primary
                    ),
                    onClick = onOpenEmbeddedSettings
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (isCheckingHeartbeat) {
                                R.string.activation_detecting_summary
                            } else {
                                R.string.activation_probe_summary
                            }
                        ),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextField(
                        value = probeText,
                        onValueChange = { probeText = it },
                        label = stringResource(R.string.activation_probe_label),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }
            }
        }


    }
}

@Composable
internal fun WeTypeSettingsApp(settingsContext: Context, window: Window? = null, previewSession: Int = 0) {
    val darkMode = isSystemInDarkTheme()
    MiuixTheme(colors = if (darkMode) darkColorScheme() else lightColorScheme()) {
        SyncSystemBars(darkMode, window)
        val glass = isRuntimeShaderSupported()
        val page = if (glass) rememberLayerBackdrop() else null
        CompositionLocalProvider(LocalSquircleEnabled provides glass) {
            // Render dialogs outside the page they sample.
            Scaffold(
                containerColor = ComposeColor.Transparent,
                // Android may request a software frame from a stopped dialog
                // during a night-mode change, after its renderer was released.
                // Miuix checks the OS version only. Its glass fill requires a GPU.
                modifier = Modifier.drawWithContent {
                    if (!glass || drawContext.canvas.nativeCanvas.isHardwareAccelerated) drawContent()
                }
            ) { _ ->
                WeTypeSettingsScreen(settingsContext, page, previewSession)
            }
        }
    }
}

@Composable
private fun SyncSystemBars(darkMode: Boolean, hostWindow: Window? = null) {
    val view = LocalView.current
    if (view.isInEditMode) return

    SideEffect {
        val window = hostWindow ?: (view.context as? Activity)?.window ?: return@SideEffect
        val systemBarColor = if (darkMode) Color.BLACK else Color.parseColor("#F7F7F7")
        window.statusBarColor = if (hostWindow == null) systemBarColor else Color.TRANSPARENT
        window.navigationBarColor = systemBarColor
        val insetsController = WindowCompat.getInsetsController(window, view)
        insetsController.isAppearanceLightStatusBars = !darkMode
        insetsController.isAppearanceLightNavigationBars = !darkMode
    }
}

private val sharedGlassFields = GlassOverrideField.entries.filter { it != GlassOverrideField.BLUR_RADII }
private val LocalSliderEdit = staticCompositionLocalOf<(Any) -> Unit> { {} }

private class AppearanceDraft(snapshot: WeTypeSettings.Snapshot) {
    var backgroundColor by mutableIntStateOf(snapshot.backgroundColor)
    var followingColors by mutableStateOf(snapshot.followingColors)
    var hyperMaterialEnabled by mutableStateOf(snapshot.hyperMaterialEnabled)
    var blurRadius by mutableIntStateOf(snapshot.blurRadius)
    var cornerRadius by mutableIntStateOf(snapshot.cornerRadius)
    var keyCornerRadius by mutableIntStateOf(snapshot.keyCornerRadius)
    var edgeHighlightEnabled by mutableStateOf(snapshot.edgeHighlightEnabled)
    var edgeHighlightIntensity by mutableIntStateOf(snapshot.edgeHighlightIntensity)
    var candidateBackgroundAlpha by mutableIntStateOf(snapshot.candidateBackgroundAlpha)
    var candidateBackgroundCorner by mutableIntStateOf(snapshot.candidateBackgroundCorner.roundToInt())
    var candidateBackgroundLeftMarginDp by mutableIntStateOf(snapshot.candidateBackgroundLeftMarginDp)
    var candidatePinyinLeftMarginDp by mutableIntStateOf(snapshot.candidatePinyinLeftMarginDp)
    var toolbarIconBgOpacity by mutableIntStateOf(snapshot.toolbarIconBgOpacity)
    var customIconPath by mutableStateOf(snapshot.customIconPath)
    var iconScale by mutableFloatStateOf(snapshot.iconScale)
    var previewGlassOverrides by mutableStateOf(snapshot.glassOverrides)
    val glassInput = mutableStateListOf(
        *GlassOverrideField.entries.map { snapshot.glassOverrides.text(it) }.toTypedArray()
    )
    val appearanceGroupColors = mutableStateListOf(
        *WeTypeAppearanceColorGroups.groups.map { snapshot.appearanceColors[it.id] ?: it.defaultColor }.toTypedArray()
    )

    fun color(colorId: String): Int {
        if (colorId == WeTypeSettings.BACKGROUND_COLOR_ID) return backgroundColor
        val index = WeTypeAppearanceColorGroups.groups.indexOfFirst { it.id == colorId }
        return appearanceGroupColors[index]
    }

    fun setColor(colorId: String, color: Int) {
        if (colorId == WeTypeSettings.BACKGROUND_COLOR_ID) {
            backgroundColor = color
        } else {
            val index = WeTypeAppearanceColorGroups.groups.indexOfFirst { it.id == colorId }
            appearanceGroupColors[index] = color
        }
    }

    fun resolvedColor(colorId: String, opposite: AppearanceDraft): Int =
        if (colorId in followingColors) opposite.color(WeTypeSettings.oppositeColorId(colorId))
        else color(colorId)

    fun parsedGlassOverrides(): GlassMaterialOverrides? = runCatching {
        GlassMaterialOverrides.parse(GlassOverrideField.entries.associateWith { glassInput[it.ordinal] })
    }.getOrNull()

    fun frostRadii(): List<Int>? {
        val field = GlassOverrideField.BLUR_RADII
        return GlassMaterialOverrides.parse(mapOf(field to glassInput[field.ordinal])).blurRadii
    }

    fun resetPalette(dark: Boolean) {
        val defaults = WeTypeSettings.defaultSnapshot(dark)
        backgroundColor = defaults.backgroundColor
        blurRadius = defaults.blurRadius
        candidateBackgroundAlpha = defaults.candidateBackgroundAlpha
        toolbarIconBgOpacity = defaults.toolbarIconBgOpacity
        defaults.appearanceColors.forEach { (id, argb) -> setColor(id, argb) }
        followingColors = defaults.followingColors
        glassInput[GlassOverrideField.BLUR_RADII.ordinal] = defaults.glassOverrides.text(GlassOverrideField.BLUR_RADII)
    }

    fun resetShared() {
        val defaults = WeTypeSettings.defaultSnapshot(false)
        cornerRadius = defaults.cornerRadius
        keyCornerRadius = defaults.keyCornerRadius
        candidateBackgroundCorner = defaults.candidateBackgroundCorner.roundToInt()
        candidateBackgroundLeftMarginDp = defaults.candidateBackgroundLeftMarginDp
        candidatePinyinLeftMarginDp = defaults.candidatePinyinLeftMarginDp
        customIconPath = defaults.customIconPath
        iconScale = defaults.iconScale
        edgeHighlightEnabled = defaults.edgeHighlightEnabled
        edgeHighlightIntensity = defaults.edgeHighlightIntensity
        hyperMaterialEnabled = defaults.hyperMaterialEnabled
        sharedGlassFields.forEach { glassInput[it.ordinal] = defaults.glassOverrides.text(it) }
    }

    fun toSnapshot() = WeTypeSettings.Snapshot(
        backgroundColor = backgroundColor,
        blurRadius = blurRadius,
        cornerRadius = cornerRadius,
        keyCornerRadius = keyCornerRadius,
        edgeHighlightEnabled = edgeHighlightEnabled,
        edgeHighlightIntensity = edgeHighlightIntensity,
        candidateBackgroundAlpha = candidateBackgroundAlpha,
        candidateBackgroundCorner = candidateBackgroundCorner.toFloat(),
        candidateBackgroundLeftMarginDp = candidateBackgroundLeftMarginDp,
        candidatePinyinLeftMarginDp = candidatePinyinLeftMarginDp,
        appearanceColors = WeTypeAppearanceColorGroups.groups.mapIndexed { index, group ->
            group.id to appearanceGroupColors[index]
        }.toMap(),
        toolbarIconBgOpacity = toolbarIconBgOpacity,
        customIconPath = customIconPath,
        iconScale = iconScale,
        hyperMaterialEnabled = hyperMaterialEnabled,
        glassOverrides = requireNotNull(parsedGlassOverrides()),
        followingColors = followingColors
    )

    companion object {
        val Saver = mapSaver(
            save = { draft: AppearanceDraft ->
                buildMap<String, Any> {
                    put("backgroundColor", draft.backgroundColor)
                    put("followingColors", ArrayList(draft.followingColors))
                    put("hyperMaterialEnabled", draft.hyperMaterialEnabled)
                    put("blurRadius", draft.blurRadius)
                    put("cornerRadius", draft.cornerRadius)
                    put("keyCornerRadius", draft.keyCornerRadius)
                    put("edgeHighlightEnabled", draft.edgeHighlightEnabled)
                    put("edgeHighlightIntensity", draft.edgeHighlightIntensity)
                    put("candidateBackgroundAlpha", draft.candidateBackgroundAlpha)
                    put("candidateBackgroundCorner", draft.candidateBackgroundCorner)
                    put("candidateBackgroundLeftMarginDp", draft.candidateBackgroundLeftMarginDp)
                    put("candidatePinyinLeftMarginDp", draft.candidatePinyinLeftMarginDp)
                    put("toolbarIconBgOpacity", draft.toolbarIconBgOpacity)
                    put("customIconPath", draft.customIconPath)
                    put("iconScale", draft.iconScale)
                    GlassOverrideField.entries.forEach { field ->
                        put("glass:${field.name}", draft.glassInput[field.ordinal])
                        put("previewGlass:${field.name}", draft.previewGlassOverrides.text(field))
                    }
                    WeTypeAppearanceColorGroups.groups.forEachIndexed { index, group ->
                        put("color:${group.id}", draft.appearanceGroupColors[index])
                    }
                }
            },
            restore = { values ->
                AppearanceDraft(WeTypeSettings.defaultSnapshot(false)).apply {
                    backgroundColor = values["backgroundColor"] as Int
                    followingColors = (values["followingColors"] as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty()
                    hyperMaterialEnabled = values["hyperMaterialEnabled"] as Boolean
                    blurRadius = values["blurRadius"] as Int
                    cornerRadius = values["cornerRadius"] as Int
                    keyCornerRadius = values["keyCornerRadius"] as Int
                    edgeHighlightEnabled = values["edgeHighlightEnabled"] as Boolean
                    edgeHighlightIntensity = values["edgeHighlightIntensity"] as Int
                    candidateBackgroundAlpha = values["candidateBackgroundAlpha"] as Int
                    candidateBackgroundCorner = values["candidateBackgroundCorner"] as Int
                    candidateBackgroundLeftMarginDp = values["candidateBackgroundLeftMarginDp"] as Int
                    candidatePinyinLeftMarginDp = values["candidatePinyinLeftMarginDp"] as Int
                    toolbarIconBgOpacity = values["toolbarIconBgOpacity"] as Int
                    customIconPath = values["customIconPath"] as String
                    iconScale = values["iconScale"] as Float
                    GlassOverrideField.entries.forEach { field ->
                        glassInput[field.ordinal] = values["glass:${field.name}"] as? String ?: ""
                    }
                    previewGlassOverrides = GlassMaterialOverrides.parse(
                        GlassOverrideField.entries.associateWith { values["previewGlass:${it.name}"] as? String ?: "" }
                    )
                    WeTypeAppearanceColorGroups.groups.forEachIndexed { index, group ->
                        appearanceGroupColors[index] = values["color:${group.id}"] as? Int ?: group.defaultColor
                    }
                }
            }
        )
    }
}

// The system clipboard preview can cover a standard bottom toast. Text-only
// toasts ignore setGravity on recent Android, so position a foreground toast
// above the preview for successful copies. No clipboard contents enter the view.
@Suppress("DEPRECATION")
private fun clipboardToast(context: Context, message: String, fill: Int, ink: Int): Toast {
    val density = context.resources.displayMetrics.density
    val horizontal = (20 * density).roundToInt()
    val vertical = (12 * density).roundToInt()
    return Toast(context).apply {
        duration = Toast.LENGTH_SHORT
        setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, 0)
        setMargin(0f, .22f)
        view = TextView(context).apply {
            text = message
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(ink)
            setPadding(horizontal, vertical, horizontal, vertical)
            background = GradientDrawable().apply {
                setColor(fill)
                cornerRadius = 24 * density
            }
        }
    }
}

@Composable
private fun WeTypeSettingsScreen(settingsContext: Context, pageBackdrop: LayerBackdrop?, previewSession: Int) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val preferencesContext = remember(settingsContext) { settingsContext }
    val isEmbeddedHost = remember(settingsContext) {
        (context.applicationContext ?: context).packageName != MODULE_PACKAGE_NAME
    }
    val profiles = remember(preferencesContext) { WeTypeSettings.readProfiles(preferencesContext) }
    val hostActivity = remember(preferencesContext) { preferencesContext.findHostActivity() }
    var launcherIconHidden by remember(hostActivity) { mutableStateOf<Boolean?>(null) }
    var launcherIconRequestCode by remember(hostActivity) { mutableStateOf<Int?>(null) }

    fun requestLauncherIcon(hidden: Boolean? = null) {
        if (launcherIconRequestCode != null) return
        val activity = hostActivity ?: return
        val requestCode = HostActivityResultBridge.registerResult { resultCode, data ->
            launcherIconRequestCode = null
            if (resultCode == Activity.RESULT_OK && data?.hasExtra(LauncherIconContract.EXTRA_HIDDEN) == true) {
                launcherIconHidden = data.getBooleanExtra(LauncherIconContract.EXTRA_HIDDEN, false)
            } else {
                Toast.makeText(context, R.string.settings_launcher_icon_failed, Toast.LENGTH_SHORT).show()
            }
        }
        launcherIconRequestCode = requestCode
        runCatching {
            // The setting stays in the host; only PackageManager work runs in the module.
            activity.startActivityForResult(LauncherIconContract.intent(hidden), requestCode)
        }.onFailure {
            HostActivityResultBridge.dispatch(requestCode, Activity.RESULT_CANCELED, null)
        }
    }

    LaunchedEffect(hostActivity) {
        requestLauncherIcon()
    }
    DisposableEffect(hostActivity) {
        onDispose {
            launcherIconRequestCode?.let(HostActivityResultBridge::unregister)
        }
    }
    var activationStatus by remember(preferencesContext) {
        mutableStateOf(ModuleActivationTracker.resolveStatusForUi(preferencesContext))
    }
    val systemDarkMode = isSystemInDarkTheme()
    val appearanceGroups = remember { WeTypeAppearanceColorGroups.groups }
    var lightDraft by rememberSaveable(stateSaver = AppearanceDraft.Saver) {
        mutableStateOf(AppearanceDraft(profiles.light.copy(followingColors = profiles.profile(false).followingColors)))
    }
    var darkDraft by rememberSaveable(stateSaver = AppearanceDraft.Saver) {
        mutableStateOf(AppearanceDraft(profiles.dark.copy(followingColors = profiles.profile(true).followingColors)))
    }
    var currentModeIsDark by rememberSaveable { mutableStateOf(systemDarkMode) }
    var section by rememberSaveable { mutableStateOf(EditorSection.HOME) }
    val draft = if (currentModeIsDark) darkDraft else lightDraft
    val listStates = EditorSection.entries.map { rememberLazyListState() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun select(target: EditorSection) {
        keyboard?.hide()
        focus.clearFocus()
        section = target
    }

    // All categories edit the same drafts. Only the home screen can close the host dialog.
    fun back() = select(if (section == EditorSection.SWIPE_COLORS) EditorSection.SHORTCUTS else EditorSection.HOME)
    BackHandler(enabled = section != EditorSection.HOME, onBack = ::back)

    // Keep the on-disk profile format compatible with older versions.
    fun shared(change: AppearanceDraft.() -> Unit) {
        lightDraft.change()
        darkDraft.change()
    }

    var appleKeySounds by rememberSaveable { mutableStateOf(profiles.appleKeySounds) }
    var numberPadFirst by rememberSaveable { mutableStateOf(profiles.numberPadFirst) }
    var wideNine by rememberSaveable { mutableStateOf(profiles.wideNine) }
    var keyFont by rememberSaveable { mutableStateOf(profiles.keyFont) }
    var candidateFollowsKeyFont by rememberSaveable { mutableStateOf(profiles.candidateFollowsKeyFont) }
    var numberBackLeft by rememberSaveable { mutableStateOf(profiles.numberBackLeft) }
    var emojiKey by rememberSaveable { mutableStateOf(profiles.emojiKey) }
    var undoDeletes by rememberSaveable { mutableStateOf(profiles.undoDeletes) }
    var swipeDelete by rememberSaveable { mutableStateOf(profiles.swipeDelete) }
    var returnAfterPaste by rememberSaveable { mutableStateOf(profiles.returnAfterPaste) }
    var shortcuts by rememberSaveable { mutableStateOf(profiles.shortcuts) }
    // An explicit settings launch starts a fresh preview, even when Doubao reuses
    // the dialog. Navigation, dropdowns and document pickers stay in this session.
    var hostLayout by remember(preferencesContext, previewSession) {
        mutableStateOf(PreviewKeySize.selectedLayout(preferencesContext))
    }
    var previewOverride by remember(previewSession, hostLayout) { mutableStateOf<SwipeLayout?>(null) }
    var shortcutKey by rememberSaveable(previewSession) { mutableStateOf<Char?>(null) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, shortcutKey == null, preferencesContext, previewSession) {
        if (focused && shortcutKey == null) {
            hostLayout = withContext(Dispatchers.IO) { PreviewKeySize.selectedLayout(preferencesContext) }
        }
    }
    val swipeLayout = previewOverride ?: hostLayout
    val layoutNames = stringArrayResource(R.array.settings_shortcut_layouts)
    fun layoutItems(selected: SwipeLayout?) = SwipeLayout.entries.map { layout ->
        DropdownItem(
            text = layoutNames[layout.ordinal], selected = selected == layout,
            icon = { modifier -> LayoutIcon(layout, modifier) },
            onClick = { previewOverride = layout }
        )
    }
    var previewSymbols by rememberSaveable { mutableStateOf(true) }
    var previewSelection by rememberSaveable(previewSession) { mutableStateOf(false) }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val keySize = remember(preferencesContext, configuration.orientation, configuration.screenWidthDp) {
        PreviewKeySize.read(preferencesContext) ?: PreviewKeySize.fallback
    }
    var previewHeight by remember(keySize) { mutableFloatStateOf(keySize.heightDp.toFloat()) }
    val swipeSample = SwipeSample(
        shortcuts, previewSymbols, keySize.units(previewHeight), swipeLayout,
        selection = previewSelection, toggleSelection = { previewSelection = !previewSelection },
        edit = { shortcutKey = it }
    )
    val colorSample = swipeSample.copy(config = shortcuts.copy(mode = SwipeHint.LINE), colors = true)
    val colorOsMaterialSupported = remember { WeTypeColorOsMaterial.isSupported }
    val glassSupported = remember { WeTypeHyperMaterial.areGlassOverridesAvailable() }
    val parsedGlassOverrides = draft.parsedGlassOverrides()
    LaunchedEffect(draft, parsedGlassOverrides) {
        // Recreating a native material during every slider tick would flash its fallback tint.
        delay(120)
        parsedGlassOverrides?.let { draft.previewGlassOverrides = it }
    }
    var hyperMaterialAvailable by remember(preferencesContext) {
        mutableStateOf(!colorOsMaterialSupported && WeTypeHyperMaterial.isAvailable(preferencesContext))
    }
    var colorOsEffects by remember(preferencesContext) {
        mutableStateOf(if (colorOsMaterialSupported) WeTypeColorOsMaterial.readEffects(preferencesContext) else null)
    }
    DisposableEffect(preferencesContext, colorOsMaterialSupported) {
        val stopObserving = if (colorOsMaterialSupported) {
            WeTypeColorOsMaterial.observeEffects(preferencesContext) {
                colorOsEffects = WeTypeColorOsMaterial.readEffects(preferencesContext)
            }
        } else {
            WeTypeHyperMaterial.observeAvailability(preferencesContext) {
                hyperMaterialAvailable = WeTypeHyperMaterial.isAvailable(preferencesContext)
            }
        }
        onDispose { stopObserving?.invoke() }
    }
    val colorOsMaterialAvailable = colorOsEffects?.let { it.blur || it.stroke } == true
    val activeColorOsEffects = colorOsEffects.takeIf { draft.hyperMaterialEnabled }
    val colorOsBlurActive = activeColorOsEffects?.blur == true
    val hyperMaterialEnabled = draft.hyperMaterialEnabled && !colorOsMaterialSupported
    val customBackgroundEffectsEnabled = !hyperMaterialEnabled && !colorOsBlurActive

    fun keyColorGroup(isDark: Boolean) = appearanceGroups.first {
        it.id == if (isDark) DARK_KEY_COLOR_GROUP_ID else LIGHT_KEY_COLOR_GROUP_ID
    }

    fun profileDraft(isDark: Boolean): AppearanceDraft = if (isDark) darkDraft else lightDraft

    fun effectiveColor(colorId: String, isDark: Boolean = currentModeIsDark): Int =
        profileDraft(isDark).resolvedColor(colorId, profileDraft(!isDark))

    fun applyColor(colorId: String, color: Int, following: Boolean) {
        val opposite = profileDraft(!currentModeIsDark)
        val oppositeId = WeTypeSettings.oppositeColorId(colorId)
        if (following && oppositeId in opposite.followingColors) {
            // Reverse a link by freezing its current visible color before removing the old link.
            opposite.setColor(oppositeId, effectiveColor(oppositeId, !currentModeIsDark))
            opposite.followingColors -= oppositeId
        }
        if (following) {
            draft.followingColors += colorId
        } else {
            draft.setColor(colorId, color)
            draft.followingColors -= colorId
        }
    }

    fun keyboardDraft() = profiles.copy(
        appleKeySounds = appleKeySounds,
        numberPadFirst = numberPadFirst,
        numberBackLeft = numberBackLeft,
        wideNine = wideNine,
        keyFont = keyFont,
        candidateFollowsKeyFont = candidateFollowsKeyFont,
        emojiKey = emojiKey,
        undoDeletes = undoDeletes,
        swipeDelete = swipeDelete,
        returnAfterPaste = returnAfterPaste,
        shortcuts = shortcuts
    )

    fun currentProfiles() = keyboardDraft().copy(
        light = lightDraft.toSnapshot(),
        dark = darkDraft.toSnapshot()
    )

    fun prepareProfiles(next: WeTypeSettings.Profiles): () -> Unit {
        val light = AppearanceDraft(next.light)
        val dark = AppearanceDraft(next.dark)
        return {
            lightDraft = light
            darkDraft = dark
            appleKeySounds = next.appleKeySounds
            numberPadFirst = next.numberPadFirst
            numberBackLeft = next.numberBackLeft
            wideNine = next.wideNine
            keyFont = next.keyFont
            candidateFollowsKeyFont = next.candidateFollowsKeyFont
            emojiKey = next.emojiKey
            undoDeletes = next.undoDeletes
            swipeDelete = next.swipeDelete
            returnAfterPaste = next.returnAfterPaste
            shortcuts = next.shortcuts
        }
    }

    val autoSave = remember(preferencesContext) {
        ProfileAutoSave(currentProfiles()) { WeTypeSettings.save(preferencesContext, it) }
    }
    val history = remember(autoSave) { ProfileHistory(autoSave.pending) }
    val recordSlider = remember(history) {
        { gesture: Any -> history.record(currentProfiles(), gesture) }
    }
    fun undoChange() {
        focus.clearFocus()
        history.record(currentProfiles())
        history.undo()?.let { prepareProfiles(it).invoke() }
    }
    fun saveFailed() {
        Toast.makeText(context, R.string.settings_save_failed, Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(autoSave) {
        // Only observe real settings. Preview mode, test height and dialog drafts stay local.
        snapshotFlow { currentProfiles() }.collectLatest { next ->
            // A previous disk write may have finished after a newer edit.
            if (next != currentProfiles()) return@collectLatest
            history.record(next)
            val previous = autoSave.pending
            if (next == previous) return@collectLatest
            autoSave.pending = next
            // Coalesce continuous edits without delaying keyboard switches or shortcuts.
            if (next.light != previous.light || next.dark != previous.dark) delay(120)
            if (!withContext(Dispatchers.IO) { autoSave.flush() }) saveFailed()
        }
    }
    DisposableEffect(autoSave) {
        onDispose {
            // Dismissing the host dialog can cancel the collector before its next frame.
            autoSave.pending = currentProfiles()
            if (!autoSave.flush()) saveFailed()
        }
    }

    fun resetNotice() {
        Toast.makeText(context, R.string.settings_reset_done, Toast.LENGTH_SHORT).show()
    }

    if (isEmbeddedHost) {
        LaunchedEffect(preferencesContext) {
            ModuleActivationTracker.syncActivationFromUiContext(preferencesContext)
        }
    } else {
        DisposableEffect(preferencesContext) {
            val listener = ModuleActivationTracker.registerStatusListener(preferencesContext) {
                activationStatus = it
            }
            onDispose {
                ModuleActivationTracker.unregisterStatusListener(preferencesContext, listener)
            }
        }
    }

    var showImport by remember { mutableStateOf(false) }
    val palette = if (currentModeIsDark) R.string.settings_palette_dark else R.string.settings_palette_light
    val keyId = keyColorGroup(currentModeIsDark).id
    val style = PreviewStyle(
        keyFace = remember(preferencesContext, keyFont) { KeyboardFonts.resolve(preferencesContext, keyFont) },
        candidateFollowsKeyFont = candidateFollowsKeyFont,
        dark = currentModeIsDark,
        layout = swipeLayout,
        backLeft = numberBackLeft,
        keys = effectiveColor(keyId),
        keyHeight = keySize.units(),
        keyCorner = draft.keyCornerRadius,
        brand = effectiveColor("theme_color"),
        candidate = effectiveColor(CANDIDATE_COLOR_GROUP_ID),
        candidateAlpha = draft.candidateBackgroundAlpha,
        candidateCorner = draft.candidateBackgroundCorner,
        candidateMargin = draft.candidateBackgroundLeftMarginDp,
        pinyinMargin = draft.candidatePinyinLeftMarginDp,
        icon = draft.customIconPath,
        iconColor = effectiveColor(ICON_COLOR_GROUP_ID),
        iconOpacity = draft.toolbarIconBgOpacity,
        iconScale = draft.iconScale,
        contour = activeColorOsEffects?.stroke == true
    )

    @Composable
    fun EditColor(title: Int, id: String, enabled: Boolean = true) {
        ColorPreferenceItem(
            backdrop = pageBackdrop,
            title = stringResource(title),
            color = effectiveColor(id),
            isDark = currentModeIsDark,
            followsOtherMode = id in draft.followingColors,
            sourceColor = effectiveColor(WeTypeSettings.oppositeColorId(id), !currentModeIsDark),
            enabled = enabled,
            onColorChange = { color, following -> applyColor(id, color, following) }
        )
    }

    @Composable
    fun ColorOpacity(title: Int, id: String, enabled: Boolean = true) {
        val color = effectiveColor(id)
        SliderPreferenceItem(
            title = stringResource(title),
            value = Color.alpha(color),
            max = 255,
            enabled = enabled && id !in draft.followingColors,
            onValueChange = { alpha -> draft.setColor(id, (alpha shl 24) or (color and 0xFFFFFF)) }
        )
    }

    @Composable
    fun EditorPreview(
        rows: Int, toolbar: Boolean = false, backdrop: LayerBackdrop? = null, swipe: SwipeSample? = null
    ) {
        Card(
            modifier = Modifier.widthIn(max = 436.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            insideMargin = PaddingValues(0.dp)
        ) {
            Column {
                if (rows > 0) {
                    KeyboardPreview(
                        glassOverrides = draft.previewGlassOverrides,
                        hyperMaterialEnabled = hyperMaterialEnabled,
                        colorOsEffects = activeColorOsEffects,
                        color = effectiveColor(WeTypeSettings.BACKGROUND_COLOR_ID),
                        blurRadius = draft.blurRadius,
                        cornerRadius = draft.cornerRadius,
                        edgeHighlightEnabled = draft.edgeHighlightEnabled,
                        edgeHighlightIntensity = draft.edgeHighlightIntensity,
                        style = style, rows = rows, toolbar = toolbar, emojiKey = emojiKey, swipe = swipe,
                        onCandidates = { select(EditorSection.CANDIDATES) },
                        onKeys = { select(EditorSection.KEYS) }
                    )
                }
                PreviewModeRow(currentModeIsDark, backdrop) { currentModeIsDark = it }
            }
        }
    }

    @Composable
    fun EditorList(page: EditorSection, modifier: Modifier, padding: PaddingValues, inlineSwipe: Boolean) {
        LazyColumn(
            state = listStates[page.ordinal],
            modifier = modifier,
            overscrollEffect = null,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (page) {
                EditorSection.HOME -> {
                    // On the index the keyboard scrolls away, keeping the shortcuts within reach.
                    item(key = "home_preview") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            EditorPreview(rows = 4)
                        }
                    }
                    item(key = "home_module_status") {
                        SettingsCard(title = null) {
                            BasicComponent(
                                title = stringResource(R.string.settings_module_status),
                                endActions = { ModuleActivationTag(status = activationStatus) }
                            )
                        }
                    }
                    item(key = "home_categories") {
                        SettingsCard(R.string.settings_home_appearance) {
                            CategoryLink(EditorSection.BACKGROUND, R.string.settings_home_background_desc,
                                R.drawable.ic_category_image, ComposeColor(0xff4c8bff), ::select)
                            CategoryDivider()
                            CategoryLink(EditorSection.KEYS, R.string.settings_home_keys_desc,
                                R.drawable.ic_category_keys, ComposeColor(0xff9b73ed), ::select)
                            CategoryDivider()
                            CategoryLink(EditorSection.FONTS, R.string.settings_home_fonts_desc,
                                R.drawable.ic_category_fonts, ComposeColor(0xffef718b), ::select)
                            CategoryDivider()
                            CategoryLink(EditorSection.CANDIDATES, R.string.settings_home_words_desc,
                                R.drawable.ic_category_words, ComposeColor(0xff31b488), ::select)
                            CategoryDivider()
                            CategoryLink(EditorSection.TOOLBAR, R.string.settings_home_toolbar_desc,
                                R.drawable.ic_category_toolbar, ComposeColor(0xfff19945), ::select)
                        }
                    }
                    item(key = "home_more") {
                        SettingsCard(null) {
                            CategoryLink(EditorSection.SHORTCUTS, R.string.settings_home_shortcuts_desc,
                                R.drawable.ic_category_swipe, ComposeColor(0xff328ce9), ::select)
                            CategoryDivider()
                            CategoryLink(EditorSection.MORE, R.string.settings_home_more_desc,
                                R.drawable.ic_category_more, ComposeColor(0xff7e8aa6), ::select)
                        }
                    }
                    item(key = "home_actions") {
                        SettingsCard(R.string.settings_saved_appearance) {
                            val colors = MiuixTheme.colorScheme
                            BasicComponent(
                                title = stringResource(R.string.settings_theme_export),
                                onClick = {
                                    val result = ThemeTransfer.export(preferencesContext, ::currentProfiles)

                                    // Resolve text in the module, but the host owns the window and its UID.
                                    val message = resources.getString(result)
                                    val toastContext = preferencesContext.applicationContext ?: preferencesContext
                                    val toast = if (result == R.string.settings_theme_copied &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                    ) {
                                        clipboardToast(
                                            toastContext, message, colors.onBackground.toArgb(), colors.background.toArgb()
                                        )
                                    } else {
                                        Toast.makeText(toastContext, message, Toast.LENGTH_SHORT)
                                    }
                                    toast.show()
                                }
                            )
                            HorizontalDivider()
                            BasicComponent(
                                title = stringResource(R.string.settings_theme_import),
                                onClick = { showImport = true }
                            )
                            HorizontalDivider()
                            BasicComponent(
                                title = stringResource(R.string.settings_visit_github_title),
                                titleColor = BasicComponentDefaults.titleColor(
                                    color = MiuixTheme.colorScheme.primary
                                ),
                                onClick = {
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://github.com/Diandd/DoubaoType_UI_Enhanced")
                                    )
                                    context.startActivity(intent)
                                }
                            )
                        }
                    }
                }
                EditorSection.BACKGROUND -> {
                    item(key = "background") {
                        SettingsCard(palette) {
                            EditColor(R.string.settings_custom_color, WeTypeSettings.BACKGROUND_COLOR_ID, !colorOsBlurActive)
                            ColorOpacity(R.string.settings_alpha_title, WeTypeSettings.BACKGROUND_COLOR_ID, !colorOsBlurActive)
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_blur_title),
                                enabled = customBackgroundEffectsEnabled,
                                value = draft.blurRadius,
                                max = 100,
                                onValueChange = { draft.blurRadius = it }
                            )
                            if (hyperMaterialEnabled && draft.parsedGlassOverrides()?.glass != null) {
                                FrostSliders(draft, enabled = hyperMaterialAvailable && glassSupported)
                            }
                            EditColor(R.string.settings_accent_brand, "theme_color")
                        }
                    }
                    item(key = "outer") {
                        SettingsCard(R.string.settings_shared) {
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_corner_title),
                                value = draft.cornerRadius,
                                max = WeTypeSettings.MAX_CORNER_RADIUS,
                                onValueChange = { shared { cornerRadius = it } }
                            )
                        }
                    }
                    item(key = "material") {
                        SettingsCard(R.string.settings_shared_material) {
                            SwitchPreference(
                                title = stringResource(
                                    if (colorOsMaterialSupported) R.string.settings_coloros_material_title
                                    else R.string.settings_hyper_material_title
                                ),
                                summary = stringResource(
                                    when {
                                        colorOsMaterialAvailable -> R.string.settings_coloros_material_desc
                                        colorOsMaterialSupported -> R.string.settings_coloros_material_unavailable
                                        hyperMaterialAvailable -> R.string.settings_hyper_material_desc
                                        else -> R.string.settings_hyper_material_unavailable
                                    }
                                ),
                                checked = draft.hyperMaterialEnabled,
                                enabled = if (colorOsMaterialSupported) colorOsMaterialAvailable else hyperMaterialAvailable,
                                onCheckedChange = { shared { this.hyperMaterialEnabled = it } }
                            )
                            if (hyperMaterialEnabled) {
                                HorizontalDivider()
                                GlassOverrideEditor(
                                    values = draft.glassInput,
                                    enabled = hyperMaterialAvailable && glassSupported,
                                    onValueChange = { index, value -> shared { glassInput[index] = value } },
                                    onReset = {
                                        val defaults = GlassMaterialOverrides().withGlassEnabled(true)
                                        shared { sharedGlassFields.forEach { glassInput[it.ordinal] = defaults.text(it) } }
                                    }
                                )
                            }
                            HorizontalDivider()
                            SwitchPreference(
                                enabled = customBackgroundEffectsEnabled,
                                title = stringResource(R.string.settings_edge_highlight_title),
                                summary = stringResource(R.string.settings_edge_highlight_desc),
                                checked = draft.edgeHighlightEnabled,
                                onCheckedChange = { shared { edgeHighlightEnabled = it } }
                            )

                            if (draft.edgeHighlightEnabled) {
                                SliderPreferenceItem(
                                    title = stringResource(R.string.settings_edge_highlight_intensity_title),
                                    enabled = customBackgroundEffectsEnabled,
                                    value = draft.edgeHighlightIntensity,
                                    max = 200,
                                    onValueChange = { shared { edgeHighlightIntensity = it } }
                                )
                            }
                        }
                    }
                }
                EditorSection.KEYS -> {
                    item(key = "keys") {
                        SettingsCard(palette) {
                            EditColor(R.string.settings_key_fill, keyId)
                            ColorOpacity(R.string.settings_key_opacity_title, keyId)
                        }
                    }
                    item(key = "key_shape") {
                        SettingsCard(R.string.settings_shared) {
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_key_corner_title),
                                value = draft.keyCornerRadius,
                                max = WeTypeSettings.MAX_KEY_CORNER_RADIUS,
                                onValueChange = { shared { keyCornerRadius = it } }
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_apple_key_sounds),
                                summary = stringResource(R.string.settings_apple_key_sounds_desc),
                                checked = appleKeySounds,
                                onCheckedChange = { appleKeySounds = it }
                            )
                        }
                    }
                    item(key = "keyboard_actions") {
                        SettingsCard(R.string.settings_keyboard_actions) {
                            val choices = stringArrayResource(R.array.settings_wide_nine_modes)
                            WindowDropdownPreference(
                                entry = DropdownEntry(WideNineMode.entries.map { mode ->
                                    DropdownItem(text = choices[mode.ordinal], selected = wideNine == mode,
                                        onClick = { wideNine = mode })
                                }),
                                title = stringResource(R.string.settings_wide_nine),
                                summary = stringResource(R.string.settings_wide_nine_desc)
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_number_pad_first),
                                summary = stringResource(R.string.settings_number_pad_first_desc),
                                checked = numberPadFirst,
                                onCheckedChange = { numberPadFirst = it }
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_number_back_left),
                                summary = stringResource(R.string.settings_number_back_left_desc),
                                checked = numberBackLeft,
                                onCheckedChange = { numberBackLeft = it }
                            )
                            NumberPadOrder(numberBackLeft, systemDarkMode, style.keyFace)
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_emoji_key),
                                summary = stringResource(R.string.settings_emoji_key_desc),
                                checked = emojiKey,
                                onCheckedChange = { emojiKey = it }
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_undo_deletes),
                                summary = stringResource(R.string.settings_undo_deletes_desc),
                                checked = undoDeletes,
                                onCheckedChange = { undoDeletes = it }
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_swipe_delete),
                                summary = stringResource(R.string.settings_swipe_delete_desc),
                                checked = swipeDelete,
                                onCheckedChange = { swipeDelete = it }
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_return_after_paste),
                                summary = stringResource(R.string.settings_return_after_paste_desc),
                                checked = returnAfterPaste,
                                onCheckedChange = { returnAfterPaste = it }
                            )
                        }
                    }
                }
                EditorSection.FONTS -> {
                    item(key = "fonts") {
                        SettingsCard(R.string.settings_shared) {
                            KeyFontPreference(preferencesContext, keyFont, style.keyFace != null, history) {
                                keyFont = it
                            }
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_candidate_follow_font),
                                summary = stringResource(R.string.settings_candidate_follow_font_desc),
                                checked = candidateFollowsKeyFont,
                                onCheckedChange = { candidateFollowsKeyFont = it }
                            )
                        }
                    }
                }
                EditorSection.CANDIDATES -> {
                    item(key = "candidates") {
                        SettingsCard(palette) {
                            EditColor(R.string.settings_accent_candidate, CANDIDATE_COLOR_GROUP_ID)
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_key_color_hook_alpha_title),
                                value = draft.candidateBackgroundAlpha,
                                max = 255,
                                onValueChange = { draft.candidateBackgroundAlpha = it }
                            )
                        }
                    }
                    item(key = "candidate_shape") {
                        SettingsCard(R.string.settings_shared) {
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_candidate_corner_title),
                                value = draft.candidateBackgroundCorner,
                                max = WeTypeSettings.MAX_CANDIDATE_BACKGROUND_CORNER,
                                onValueChange = { shared { candidateBackgroundCorner = it } }
                            )
                            MarginSlider(R.string.settings_candidate_background_left_margin_title, draft.candidateBackgroundLeftMarginDp) { value ->
                                shared { candidateBackgroundLeftMarginDp = value }
                            }
                            MarginSlider(R.string.settings_candidate_pinyin_margin_title, draft.candidatePinyinLeftMarginDp) { value ->
                                shared { candidatePinyinLeftMarginDp = value }
                            }
                        }
                    }
                }
                EditorSection.TOOLBAR -> {
                    item(key = "toolbar") {
                        SettingsCard(palette) {
                            EditColor(R.string.settings_accent_svg, ICON_COLOR_GROUP_ID)
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_toolbar_icon_bg_opacity_title),
                                value = draft.toolbarIconBgOpacity,
                                max = 255,
                                onValueChange = { draft.toolbarIconBgOpacity = it }
                            )
                        }
                    }
                    item(key = "icon") {
                        SettingsCard(R.string.settings_shared) {
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_icon_scale_title),
                                value = draft.iconScale,
                                range = WeTypeSettings.MIN_ICON_SCALE..WeTypeSettings.MAX_ICON_SCALE,
                                step = 0.05f,
                                format = { "${(it * 100).roundToInt()}%" },
                                onValueChange = { shared { iconScale = it } }
                            )

                            IconShapePreferenceItem(
                                value = draft.customIconPath,
                                onValueChange = { shared { customIconPath = it } },
                                onReset = { shared { customIconPath = WeTypeSettings.DEFAULT_CUSTOM_ICON_PATH } }
                            )
                        }
                    }
                }
                EditorSection.SWIPE_COLORS -> {
                    if (inlineSwipe) item(key = "colors_preview") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            EditorPreview(4, swipe = colorSample)
                        }
                    }
                    item(key = "colors_master") {
                        SettingsCard(null) {
                            SwitchPreference(
                                title = stringResource(R.string.settings_shortcuts_colors_enabled),
                                summary = stringResource(R.string.settings_shortcuts_colors_help),
                                checked = shortcuts.highlight,
                                onCheckedChange = { shortcuts = shortcuts.copy(highlight = it) }
                            )
                        }
                    }
                    if (shortcuts.highlight) item(key = "colors_detail") {
                        SettingsCard(R.string.settings_shortcuts_colors_group) {
                            val chinese = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "zh"
                            shortcuts.accents.entries.forEachIndexed { index, (action, accent) ->
                                if (index > 0) HorizontalDivider()
                                val description = when (action) {
                                    SwipeAction.SELECT_ALL -> R.string.settings_shortcuts_select_state
                                    SwipeAction.CUT_ALL, SwipeAction.COPY_ALL -> R.string.settings_shortcuts_whole_state
                                    SwipeAction.CUT, SwipeAction.COPY -> R.string.settings_shortcuts_selection_state
                                    SwipeAction.PASTE -> R.string.settings_shortcuts_paste_state
                                    SwipeAction.UNDO -> R.string.settings_shortcuts_undo_state
                                    SwipeAction.REDO -> R.string.settings_shortcuts_redo_state
                                    else -> return@forEachIndexed
                                }
                                fun update(next: SwipeAccent) {
                                    shortcuts = shortcuts.copy(accents = shortcuts.accents + (action to next))
                                }
                                ColorPreferenceItem(
                                    backdrop = pageBackdrop, title = action.title(chinese),
                                    color = accent.color(currentModeIsDark), isDark = currentModeIsDark,
                                    followsOtherMode = false, sourceColor = accent.color(!currentModeIsDark),
                                    description = stringResource(description), highlighted = accent.enabled,
                                    onHighlight = { update(accent.copy(enabled = it)) },
                                    onColorChange = { color, _ ->
                                        update(if (currentModeIsDark) accent.copy(dark = color) else accent.copy(light = color))
                                    }
                                )
                            }
                        }
                    }
                    if (shortcuts.highlight) item(key = "colors_reset") {
                        SettingsCard(null) {
                            BasicComponent(
                                title = stringResource(R.string.settings_shortcuts_colors_reset),
                                onClick = {
                                    shortcuts = shortcuts.copy(accents = shortcuts.accents.mapValues { (action, old) ->
                                        val palette = SwipeAccent.defaults.getValue(action)
                                        if (currentModeIsDark) old.copy(dark = palette.dark) else old.copy(light = palette.light)
                                    })
                                }
                            )
                        }
                    }
                }
                EditorSection.SHORTCUTS -> {
                    if (inlineSwipe) item(key = "swipe_preview") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            EditorPreview(4, swipe = swipeSample)
                        }
                    }
                    item(key = "swipe_options") {
                        SettingsCard(null) {
                            SwitchPreference(
                                title = stringResource(R.string.settings_shortcuts_enabled),
                                summary = stringResource(R.string.settings_shortcuts_desc),
                                checked = shortcuts.enabled,
                                onCheckedChange = { shortcuts = shortcuts.copy(enabled = it) }
                            )
                            HorizontalDivider()
                            SwitchPreference(
                                title = stringResource(R.string.settings_shortcuts_smart_cut_copy),
                                summary = stringResource(R.string.settings_shortcuts_smart_cut_copy_desc),
                                checked = shortcuts.smartCutCopy,
                                onCheckedChange = { shortcuts = shortcuts.copy(smartCutCopy = it) }
                            )
                            HorizontalDivider()
                            WindowDropdownPreference(
                                entry = DropdownEntry(layoutItems(swipeLayout)),
                                title = stringResource(R.string.settings_shortcut_layout),
                                summary = stringResource(R.string.settings_shortcut_layout_desc)
                            )
                            HorizontalDivider()
                            val modes = stringArrayResource(R.array.settings_shortcuts_modes)
                            WindowDropdownPreference(
                                entry = DropdownEntry(SwipeHint.entries.map { mode ->
                                    DropdownItem(
                                        text = modes[mode.ordinal], selected = shortcuts.mode == mode,
                                        icon = { modifier -> SwipeHintKey(mode, swipeSample, style.keyFace, modifier) },
                                        onClick = { shortcuts = shortcuts.copy(mode = mode) }
                                    )
                                }),
                                title = stringResource(R.string.settings_shortcuts_mode),
                                summary = if (shortcuts.mode == SwipeHint.AUTO)
                                    stringResource(R.string.settings_shortcuts_auto) else null
                            )
                            HorizontalDivider()
                            ArrowPreference(
                                title = stringResource(R.string.settings_shortcuts_colors),
                                summary = stringResource(if (shortcuts.highlight) R.string.settings_shortcuts_colors_desc
                                    else R.string.settings_shortcuts_colors_off),
                                onClick = { select(EditorSection.SWIPE_COLORS) }
                            )
                        }
                    }
                    item(key = "swipe_demo") {
                        SettingsCard(R.string.settings_shortcuts_preview) {
                            if (swipeLayout != SwipeLayout.NUMBERS) {
                                SwitchPreference(
                                    title = stringResource(R.string.settings_shortcuts_symbols),
                                    checked = previewSymbols,
                                    onCheckedChange = { previewSymbols = it }
                                )
                                HorizontalDivider()
                            }
                            SliderPreferenceItem(
                                title = stringResource(R.string.settings_shortcuts_height),
                                value = previewHeight, step = 1f,
                                range = minOf(32f, keySize.heightDp.toFloat())..maxOf(52f, keySize.heightDp.toFloat()),
                                format = { "${it.roundToInt()} dp" }, onValueChange = { previewHeight = it }
                            )
                        }
                    }
                    val bound = swipeSample.bindings
                    if (bound.isNotEmpty()) item(key = "swipe_keys_" + swipeLayout.name) {
                        SettingsCard(R.string.settings_shortcuts_assigned) {
                            val chinese = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "zh"
                            swipeLayout.keys.filter { it in bound }.forEachIndexed { index, key ->
                                val binding = bound.getValue(key)
                                if (index > 0) HorizontalDivider()
                                ShortcutPreference(
                                    title = "${swipeLayout.label(key)}    ${binding.action.title(chinese)}",
                                    text = binding.text,
                                    onClick = { shortcutKey = key }
                                )
                            }
                        }
                    }
                }
                EditorSection.MORE -> {
                    item(key = "module") {
                        SettingsCard(R.string.settings_module) {
                            SwitchPreference(
                                title = stringResource(R.string.settings_hide_launcher_icon_title),
                                summary = stringResource(
                                    R.string.settings_hide_launcher_icon_desc,
                                    SecretCodeReceiver.SECRET_CODE
                                ),
                                checked = launcherIconHidden == true,
                                enabled = launcherIconHidden != null && launcherIconRequestCode == null,
                                onCheckedChange = { requestLauncherIcon(it) }
                            )
                        }
                    }
                    item(key = "resets") {
                        SettingsCard(R.string.settings_reset_appearance) {
                            BasicComponent(
                                title = stringResource(R.string.settings_reset_light),
                                summary = stringResource(R.string.settings_reset_light_desc),
                                onClick = {
                                    lightDraft.resetPalette(dark = false)
                                    resetNotice()
                                }
                            )
                            HorizontalDivider()
                            BasicComponent(
                                title = stringResource(R.string.settings_reset_dark),
                                summary = stringResource(R.string.settings_reset_dark_desc),
                                onClick = {
                                    darkDraft.resetPalette(dark = true)
                                    resetNotice()
                                }
                            )
                            HorizontalDivider()
                            BasicComponent(
                                title = stringResource(R.string.settings_reset_shared),
                                summary = stringResource(R.string.settings_reset_shared_desc),
                                onClick = {
                                    shared { resetShared() }
                                    resetNotice()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val surface = MiuixTheme.colorScheme.surface
    BoxWithConstraints(
        Modifier.fillMaxSize().background(surface)
            .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier)
            // GlassTopAppBar owns the top inset, including the area behind the status bar.
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .clipToBounds()
    ) {
        val previewWidth = minOf(maxWidth, 436.dp) - 52.dp
        val editing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        AnimatedContent(
            targetState = section,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val returning = targetState == EditorSection.HOME || initialState == EditorSection.SWIPE_COLORS
                val enter = slideInHorizontally(tween(260)) { if (returning) -it / 4 else it }
                val exit = slideOutHorizontally(tween(260)) { if (returning) it else -it / 4 }
                (enter togetherWith exit).apply { targetContentZIndex = if (returning) -1f else 1f }
            },
            label = "Settings navigation"
        ) { page ->
            // Keep the outgoing and incoming pages' layers independent during navigation.
            val list = listStates[page.ordinal]
            // Keep every letter reachable when the pinned preview would lose rows.
            val sample = when (page) {
                EditorSection.SHORTCUTS -> swipeSample
                EditorSection.SWIPE_COLORS -> colorSample
                else -> null
            }
            val rows = KeyboardSample.rowsFor(previewWidth.value, maxHeight.value, sample?.height ?: style.keyHeight)
            val inlineSwipe = sample != null && (rows < 4 || maxHeight < 710.dp)
            val scroll = MiuixScrollBehavior()
            val body = if (pageBackdrop != null) rememberLayerBackdrop(backgroundColor = surface) else null
            Scaffold(
                containerColor = surface,
                topBar = {
                    GlassTopAppBar(
                        title = stringResource(page.title),
                        expandable = false,
                        isContentScrolled = list.canScrollBackward,
                        scrollBehavior = scroll,
                        backdrop = body,
                        progressiveBlur = body != null,
                        navigationIcon = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (page != EditorSection.HOME) {
                                    GlassIconButton(onClick = ::back) {
                                        Icon(
                                            imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                            contentDescription = stringResource(R.string.settings_home_back),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                val follow = DropdownItem(
                                    text = stringResource(R.string.settings_preview_follow) + " · " + layoutNames[hostLayout.ordinal],
                                    selected = previewOverride == null,
                                    onClick = { previewOverride = null }
                                )
                                PreviewLayoutMenu(
                                    entry = DropdownEntry(listOf(follow) + layoutItems(previewOverride)),
                                    previewSession = previewSession
                                )
                            }
                        },
                        actions = {
                            val label = stringResource(R.string.settings_undo_change)
                            if (history.canUndo) {
                                GlassIconButton(onClick = ::undoChange) {
                                    ShortcutIcon(SwipeAction.UNDO, MiuixTheme.colorScheme.primary,
                                        Modifier.size(24.dp).semantics { contentDescription = label })
                                }
                            }
                        },
                        bottomContent = {
                            if (page != EditorSection.HOME && !editing && !inlineSwipe) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    EditorPreview(rows, page == EditorSection.TOOLBAR, body, sample)
                                }
                            }
                        }
                    )
                }
            ) { padding ->
                CompositionLocalProvider(LocalSliderEdit provides recordSlider) {
                    EditorList(
                        page,
                        Modifier.fillMaxSize()
                            .then(if (body != null) Modifier.layerBackdrop(body) else Modifier.background(surface))
                            .navigationBarsPadding().imePadding().overScrollVertical()
                            .nestedScroll(scroll.nestedScrollConnection),
                        padding, inlineSwipe
                    )
                }
            }
        }

        shortcutKey?.let { key ->
            ShortcutDialog(pageBackdrop, swipeLayout.label(key), swipeSample.bindings[key],
                onDismiss = { shortcutKey = null },
                onBind = { shortcuts = shortcuts.assign(key, it, swipeLayout) }
            )
        }
        ThemeImportDialog(
            backdrop = pageBackdrop,
            show = showImport,
            onDismiss = { showImport = false },
            onImport = { source ->
                ThemeTransfer.importProfiles(source, keyboardDraft(), autoSave::importProfiles, ::prepareProfiles)
            }
        )
    }
}

@Composable
private fun ShortcutPreference(title: String, text: String, onClick: () -> Unit) {
    if (text.isEmpty()) {
        ArrowPreference(title = title, onClick = onClick)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth * .42f
        ArrowPreference(
            title = title,
            onClick = onClick,
            endActions = {
                Text(
                    text = text, modifier = Modifier.widthIn(max = available),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        )
    }
}

@Composable
private fun PreviewLayoutMenu(entry: DropdownEntry, previewSession: Int) {
    var expanded by remember(previewSession) { mutableStateOf(false) }
    Box {
        GlassIconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = MiuixIcons.Symbol.Keyboard.toImageVector(),
                contentDescription = stringResource(R.string.settings_preview_layout),
                modifier = Modifier.size(22.dp)
            )
        }
        WindowDropdownPopup(
            entry = entry,
            show = expanded,
            onDismiss = { expanded = false },
            maxHeight = null,
            dropdownColors = DropdownDefaults.dropdownColors()
        )
    }
}

private enum class EditorSection(val title: Int) {
    HOME(R.string.settings_title),
    BACKGROUND(R.string.settings_wall),
    KEYS(R.string.settings_keys),
    FONTS(R.string.settings_fonts),
    CANDIDATES(R.string.settings_words),
    TOOLBAR(R.string.settings_toolbar),
    SHORTCUTS(R.string.settings_shortcuts),
    SWIPE_COLORS(R.string.settings_shortcuts_colors),
    MORE(R.string.settings_more)
}

private val CategoryIconSize = 34.dp
private val CategoryIconGap = 10.dp

@Composable
private fun CategoryLink(
    section: EditorSection,
    description: Int,
    image: Int,
    tint: ComposeColor,
    navigate: (EditorSection) -> Unit
) {
    ArrowPreference(
        title = stringResource(section.title),
        summary = stringResource(description),
        startAction = {
            Image(
                painter = painterResource(image),
                contentDescription = null,
                // ArrowPreference already adds 8.dp between the start action and the text.
                modifier = Modifier.padding(end = CategoryIconGap - 8.dp).size(CategoryIconSize)
                    .clip(ContinuousRoundedRectangle(10.dp)).background(tint).padding(6.dp)
            )
        },
        onClick = { navigate(section) }
    )
}

@Composable
private fun CategoryDivider() {
    HorizontalDivider(modifier = Modifier.padding(start = 16.dp + CategoryIconSize + CategoryIconGap, end = 16.dp))
}

@Composable
private fun SettingsCard(title: Int?, content: @Composable () -> Unit) {
    if (title != null) SmallTitle(text = stringResource(title))
    Card(
        modifier = Modifier.padding(horizontal = 16.dp),
        insideMargin = PaddingValues(0.dp)
    ) {
        Column { content() }
    }
}


@Composable
private fun ModuleActivationTag(
    status: ModuleActivationTracker.ActivationStatus,
    modifier: Modifier = Modifier
) {
    val backgroundColor = if (status.isActive) {
        ComposeColor(0xFF4F9A71)
    } else {
        ComposeColor(0xFFC86F67)
    }
    val label = if (status.isActive) {
        stringResource(R.string.settings_module_active_tag)
    } else {
        stringResource(R.string.settings_module_inactive_tag)
    }
    Box(
        modifier = modifier
            .clip(ContinuousRoundedRectangle(999.dp))
            .background(backgroundColor)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = ComposeColor.White,
            style = MiuixTheme.textStyles.body2
        )
    }
}

@Composable
private fun PreviewModeRow(dark: Boolean, backdrop: LayerBackdrop?, onMode: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.settings_preview_palette),
            style = MiuixTheme.textStyles.body1,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Box(Modifier.width(144.dp)) {
            // The home preview lives in the list itself and must not sample its own layer.
            GlassSegmentedTabRow(
                tabs = listOf(stringResource(R.string.settings_light_mode), stringResource(R.string.settings_dark_mode)),
                selectedIndex = if (dark) 1 else 0,
                onSelect = { onMode(it == 1) },
                height = maxOf(38.dp, with(LocalDensity.current) { 14.sp.toDp() * 1.5f + 10.dp }),
                backdrop = backdrop ?: rememberLayerBackdrop(),
                surfaceAlpha = if (backdrop == null) 0f else 1f,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun KeyboardPreview(
    glassOverrides: GlassMaterialOverrides,
    hyperMaterialEnabled: Boolean,
    colorOsEffects: WeTypeColorOsMaterial.Effects?,
    color: Int,
    blurRadius: Int,
    cornerRadius: Int,
    edgeHighlightEnabled: Boolean,
    edgeHighlightIntensity: Int,
    style: PreviewStyle,
    rows: Int,
    toolbar: Boolean,
    emojiKey: Boolean,
    swipe: SwipeSample?,
    onCandidates: () -> Unit,
    onKeys: () -> Unit
) {
    val isDark = style.dark
    val colorOsBlurActive = colorOsEffects?.blur == true
    val density = LocalDensity.current
    val systemBackgroundActive = hyperMaterialEnabled || colorOsBlurActive
    val material = remember(systemBackgroundActive, isDark, color, blurRadius, density) {
        if (systemBackgroundActive) null else WeTypeGlassMaterial(isDark, color, blurRadius, density.density)
    }
    val previewEffect = remember(systemBackgroundActive, isDark, blurRadius, density) {
        material?.previewEffect()?.asComposeRenderEffect()
    }
    val displayColor = when {
        colorOsBlurActive -> WeTypeColorOsMaterial.backgroundTint(isDark)
        hyperMaterialEnabled && glassOverrides.glass == null -> WeTypeHyperMaterial.fallbackColor(isDark)
        material != null -> material.referenceColor
        else -> color
    }
    val previewBlur = when {
        colorOsBlurActive -> Modifier.blur(with(density) { WeTypeColorOsMaterial.BACKGROUND_BLUR_RADIUS.toDp() })
        previewEffect != null -> Modifier.graphicsLayer { renderEffect = previewEffect }
        material != null -> Modifier.blur(with(density) { material.previewRadius.toDp() })
        else -> Modifier
    }
    val previewCornerValue = cornerRadius.coerceIn(0, WeTypeSettings.MAX_CORNER_RADIUS)
    val previewCorner = previewCornerValue.dp
    val previewShape = createWeTypeContinuousRoundedShape(
        topStart = CornerSize(previewCorner),
        topEnd = CornerSize(previewCorner),
        bottomEnd = CornerSize(0.dp),
        bottomStart = CornerSize(0.dp)
    )
    // Keep the glass blur inside the sample, above the attached mode row.
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        Image(
            painter = painterResource(R.drawable.natural_texture_004),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
        Box(Modifier.padding(start = 10.dp, top = 12.dp, end = 10.dp).fillMaxWidth()) {
            if (hyperMaterialEnabled) {
                HyperMaterialPreview(
                    overrides = glassOverrides,
                    tintColor = color,
                    isDark = isDark,
                    cornerRadius = cornerRadius,
                    modifier = Modifier.matchParentSize().clip(previewShape)
                )
            } else {
                Box(Modifier.matchParentSize().clip(previewShape)) {
                    Image(
                        painter = painterResource(R.drawable.natural_texture_004),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().then(previewBlur)
                    )
                    val coating = when {
                        material == null -> displayColor
                        previewEffect != null -> material.coating
                        else -> material.fallbackTint
                    }
                    Box(Modifier.matchParentSize().background(ComposeColor(coating)))
                }
                if (material != null && edgeHighlightEnabled && edgeHighlightIntensity > 0) {
                    val radius = with(density) { previewCorner.toPx() }
                    val corners = remember(radius) { WeTypeCornerRadii(radius, radius, 0f, 0f) }
                    val highlight = remember {
                        WeTypeGlassHighlight(material, corners, edgeHighlightIntensity, localBackdrop = true)
                    }
                    Box(Modifier.matchParentSize().drawWithCache {
                        highlight.updateStyle(material, corners, edgeHighlightIntensity)
                        highlight.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                        onDrawBehind { drawIntoCanvas { highlight.draw(it.nativeCanvas) } }
                    })
                }
            }
            KeyboardSampleView(
                style = style,
                outerCorner = previewCorner,
                rows = rows,
                toolbar = toolbar,
                emojiKey = emojiKey,
                swipe = swipe,
                onCandidates = onCandidates,
                onKeys = onKeys,
                modifier = Modifier.clip(previewShape)
            )
        }
    }
}

@Composable
private fun FrostSliders(draft: AppearanceDraft, enabled: Boolean) {
    val radii = draft.frostRadii() ?: GlassSliderParameter.startingBlurRadii()
    listOf(R.string.settings_glass_frost_small, R.string.settings_glass_frost_large).forEachIndexed { index, title ->
        SliderPreferenceItem(
            title = stringResource(title), value = radii[index].toFloat(),
            range = 0f..400f, step = 1f, enabled = enabled,
            format = { "${it.roundToInt()} px" },
            onValueChange = { value ->
                val updated = radii.toMutableList().apply { this[index] = value.roundToInt() }
                draft.glassInput[GlassOverrideField.BLUR_RADII.ordinal] = updated.joinToString(", ")
            }
        )
    }
}

@Composable
private fun GlassOverrideEditor(
    values: List<String>,
    enabled: Boolean,
    onValueChange: (Int, String) -> Unit,
    onReset: () -> Unit
) {
    fun read(field: GlassOverrideField) = runCatching {
        GlassMaterialOverrides.parse(mapOf(field to values[field.ordinal]))
    }.getOrNull()
    val glass = read(GlassOverrideField.GLASS)?.glass
    val radii = read(GlassOverrideField.BLUR_RADII)?.blurRadii ?: GlassSliderParameter.startingBlurRadii()
    val bloom = read(GlassOverrideField.BLOOM)?.bloom ?: GlassSliderParameter.startingBloom()
    val valid = GlassOverrideField.entries.all { read(it) != null }
    SwitchPreference(
        title = stringResource(R.string.settings_glass_custom),
        summary = stringResource(
            if (enabled) R.string.settings_glass_custom_desc else R.string.settings_glass_unavailable
        ),
        checked = glass != null,
        enabled = enabled && valid,
        onCheckedChange = { checked ->
            val current = GlassMaterialOverrides(glass, radii, bloom)
            val updated = current.withGlassEnabled(checked)
            sharedGlassFields.forEach { onValueChange(it.ordinal, updated.text(it)) }
        }
    )
    if (glass == null && valid) return
    HorizontalDivider()
    if (glass != null) {
        val labels = mapOf(
            GlassSliderParameter.LIGHT_ANGLE to R.string.settings_glass_light_angle,
            GlassSliderParameter.LIGHT_INTENSITY to R.string.settings_glass_light_intensity,
            GlassSliderParameter.REFRACTION to R.string.settings_glass_refraction,
            GlassSliderParameter.DEPTH to R.string.settings_glass_depth,
            GlassSliderParameter.SPLAY to R.string.settings_glass_splay,
            GlassSliderParameter.THICKNESS to R.string.settings_glass_thickness,
            GlassSliderParameter.EDGE_CURVE to R.string.settings_glass_edge_curve
        )
        @Composable
        fun ParameterSlider(parameter: GlassSliderParameter, bloomMode: Boolean = false) {
            val label = stringResource(
                if (!bloomMode && parameter == GlassSliderParameter.LIGHT_INTENSITY) R.string.settings_glass_edge_lighten
                else if (!bloomMode && parameter == GlassSliderParameter.SPLAY) R.string.settings_glass_lighten_angle
                else labels.getValue(parameter)
            )
            SliderPreferenceItem(
                title = if (bloomMode) stringResource(R.string.settings_glass_highlight_parameter, label) else label,
                value = if (bloomMode) parameter.readBloom(bloom) else parameter.read(glass),
                range = parameter.range,
                step = parameter.step,
                enabled = enabled && valid,
                format = { value ->
                    when (parameter) {
                        GlassSliderParameter.LIGHT_ANGLE, GlassSliderParameter.SPLAY -> "${value.roundToInt()}°"
                        GlassSliderParameter.LIGHT_INTENSITY -> "${value.roundToInt()}%"
                        GlassSliderParameter.DEPTH, GlassSliderParameter.THICKNESS -> "${value.roundToInt()} px"
                        else -> String.format(java.util.Locale.ROOT, "%.2f", value)
                    }
                },
                onValueChange = {
                    val field = if (bloomMode) GlassOverrideField.BLOOM else GlassOverrideField.GLASS
                    val updated = if (bloomMode) parameter.writeBloom(bloom, it) else parameter.write(glass, it)
                    onValueChange(field.ordinal, updated.joinToString(", "))
                }
            )
        }
        GlassSliderParameter.entries.forEach { ParameterSlider(it) }
        val unsupported = stringResource(R.string.settings_glass_unsupported)
        SliderPreferenceItem(
            title = stringResource(R.string.settings_glass_dispersion),
            value = 0f, range = 0f..100f, step = 1f,
            enabled = false, format = { unsupported }, onValueChange = {}
        )
        GlassSliderParameter.entries.filter { it.bloomIndex != null }.forEach {
            ParameterSlider(it, bloomMode = true)
        }
    }
    HorizontalDivider()
    var rawExpanded by rememberSaveable { mutableStateOf(false) }
    val showRaw = rawExpanded || !valid
    val arrowRotation by animateFloatAsState(
        targetValue = if (showRaw) 90f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "GlassRawArrowRotation"
    )
    BasicComponent(
        title = stringResource(R.string.settings_glass_raw),
        summary = stringResource(if (showRaw) R.string.settings_glass_collapse else R.string.settings_glass_expand),
        onClick = { rawExpanded = !rawExpanded },
        endActions = {
            Icon(
                imageVector = MiuixIcons.Symbol.ArrowRight.toImageVector(),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(width = 10.dp, height = 16.dp).rotate(arrowRotation)
            )
        }
    )
    if (showRaw) GlassRawOverrideEditor(values, enabled, onValueChange)
    ArrowPreference(
        title = stringResource(R.string.settings_glass_reset),
        summary = stringResource(R.string.settings_glass_reset_desc),
        onClick = onReset
    )
}

@Composable
private fun GlassRawOverrideEditor(
    values: List<String>,
    enabled: Boolean,
    onValueChange: (Int, String) -> Unit
) {
    val titles = listOf(R.string.settings_glass_params, R.string.settings_glass_blur,
        R.string.settings_glass_bloom, R.string.settings_glass_type)
    val descriptions = listOf(R.string.settings_glass_params_desc, R.string.settings_glass_blur_desc,
        R.string.settings_glass_bloom_desc, R.string.settings_glass_type_desc)
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            text = stringResource(R.string.settings_glass_raw_summary),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        sharedGlassFields.filter { it != GlassOverrideField.MATERIAL_TYPE }.forEach { field ->
            val index = field.ordinal
            // Incomplete vectors must not replace the last valid value or block other saves.
            var incomplete by rememberSaveable(values[index]) { mutableStateOf<String?>(null) }
            Column(Modifier.fillMaxWidth().padding(top = 16.dp).alpha(if (enabled) 1f else 0.38f)) {
                Text(stringResource(titles[index]), style = MiuixTheme.textStyles.main)
                Text(stringResource(descriptions[index]), style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.height(8.dp))
                TextField(
                    value = incomplete ?: values[index],
                    enabled = enabled,
                    onValueChange = { text ->
                        if (text.length <= 4096) {
                            if (GlassMaterialOverrides.isValid(field, text)) {
                                incomplete = null
                                onValueChange(index, text)
                            } else incomplete = text
                        }
                    },
                    label = stringResource(R.string.settings_glass_default),
                    singleLine = field == GlassOverrideField.MATERIAL_TYPE || field == GlassOverrideField.BLUR_RADII,
                    modifier = Modifier.fillMaxWidth().revealOnIme()
                )
                if (incomplete != null) {
                    Text(stringResource(R.string.settings_glass_invalid), color = MiuixTheme.colorScheme.error,
                        style = MiuixTheme.textStyles.body2)
                }
            }
        }
    }

}


@Composable
private fun HyperMaterialPreview(
    overrides: GlassMaterialOverrides,
    tintColor: Int,
    isDark: Boolean,
    cornerRadius: Int,
    modifier: Modifier
) {
    key(overrides) {
        AndroidView(
            modifier = modifier,
            factory = { context -> HyperMaterialPreviewLayout(context, overrides) },
            update = { it.updateStyle(isDark, cornerRadius, tintColor) },
            onRelease = { it.releaseMaterial() }
        )
    }
}

private class HyperMaterialPreviewLayout(context: Context, overrides: GlassMaterialOverrides) : FrameLayout(context) {
    private val backdrop = ImageView(context).apply {
        setImageResource(R.drawable.natural_texture_004)
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val panel = FrameLayout(context)
    private val material = WeTypeHyperMaterial(panel, overrides, sampleBehindWindow = false)
    private var isDark = false
    private var cornerRadius = 0
    private var tintColor = Color.TRANSPARENT
    private var outlineGeometry: Triple<Int, Int, WeTypeCornerRadii>? = null
    private var outlinePath: Path? = null

    init {
        clipChildren = false
        clipToPadding = false
        // Native siblings give MIUI a local sampling source before the material RenderNode.
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        panel.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outlinePath?.let(outline::setPath)
            }
        }
        panel.clipToOutline = true
    }

    fun updateStyle(isDark: Boolean, cornerRadius: Int, tintColor: Int) {
        this.isDark = isDark
        this.cornerRadius = cornerRadius
        this.tintColor = tintColor
        renderMaterial()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        renderMaterial()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        // The expanded effect sibling must never determine this preview's size.
        backdrop.layout(0, 0, width, height)
        panel.layout(0, 0, width, height)
        renderMaterial()
    }

    private fun renderMaterial() {
        if (!isAttachedToWindow || width <= 0 || height <= 0) return
        val radius = cornerRadius * resources.displayMetrics.density
        val radii = WeTypeCornerRadii(radius, radius, 0f, 0f)
        val geometry = Triple(width, height, radii)
        if (outlineGeometry != geometry) {
            outlinePath = createWeTypeContinuousRoundedPath(width.toFloat(), height.toFloat(), radii)
            outlineGeometry = geometry
            panel.invalidateOutline()
        }
        if (material.apply(isDark, tintColor)) material.updateGeometry(radii)
        else panel.setBackgroundColor(WeTypeHyperMaterial.fallbackColor(isDark))
    }

    fun releaseMaterial() = material.clear()

    override fun onDetachedFromWindow() {
        material.clear()
        super.onDetachedFromWindow()
    }
}


// The embedded settings dialog can have no ActivityResultRegistryOwner.
// In that case launch from the host activity and consume its result once.
@Composable
private fun rememberDocumentPicker(types: Array<String>, onPicked: (Uri) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val picked by rememberUpdatedState(onPicked)
    val launcher = LocalActivityResultRegistryOwner.current?.let {
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(picked) }
    }
    val activity = remember(context) { context.findHostActivity() }
    var pending by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(activity) {
        onDispose { pending?.let(HostActivityResultBridge::unregister) }
    }
    if (launcher == null && activity == null) return null
    return {
        runCatching {
            if (launcher != null) {
                launcher.launch(types)
            } else if (pending == null && activity != null) {
                val code = HostActivityResultBridge.register { result, uri ->
                    pending = null
                    if (result == Activity.RESULT_OK && uri != null) picked(uri)
                }
                pending = code
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                activity.startActivityForResult(intent, code)
            }
        }.onFailure { error ->
            pending?.let(HostActivityResultBridge::unregister)
            pending = null
            Toast.makeText(context, error.message ?: error.javaClass.simpleName, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun KeyFontPreference(
    host: Context, value: KeyFont, loaded: Boolean, history: ProfileHistory, onChange: (KeyFont) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    val picker = rememberDocumentPicker(arrayOf("*/*")) { uri ->
        val keep = history.fontIds() + value.fileId
        importing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { KeyboardFonts.importFile(host, uri, keep) }
            }
            importing = false
            result.onSuccess(onChange).onFailure {
                Toast.makeText(context, R.string.settings_font_error, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val choices = stringArrayResource(R.array.settings_font_modes)
    val missing = value.mode == KeyFontMode.CUSTOM && !loaded
    WindowDropdownPreference(
        title = stringResource(R.string.settings_font_title),
        entry = DropdownEntry(KeyFontMode.entries.map { mode ->
            DropdownItem(text = choices[mode.ordinal], selected = value.mode == mode, onClick = {
                if (!importing) {
                    if (mode == KeyFontMode.CUSTOM && (value.fileId.isEmpty() || missing)) picker?.invoke()
                    else onChange(value.copy(mode = mode))
                }
            })
        }),
        summary = if (missing) stringResource(R.string.settings_font_missing) else null
    )
    if (picker != null) {
        HorizontalDivider()
        ArrowPreference(
            title = stringResource(when {
                importing -> R.string.settings_font_loading
                value.fileId.isEmpty() || missing -> R.string.settings_font_import
                else -> R.string.settings_font_replace
            }),
            summary = value.label.ifBlank { stringResource(R.string.settings_font_formats) },
            onClick = { if (!importing) picker() }
        )
    }
}

@Composable
private fun IconShapePreferenceItem(
    value: String,
    onValueChange: (String) -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var incomplete by remember(value) { mutableStateOf<String?>(null) }

    fun updateIcon(text: String): Boolean {
        if (runCatching { ThemeJson.validateIcon(text) }.isFailure) {
            incomplete = text
            return false
        }
        incomplete = null
        onValueChange(text)
        return true
    }

    fun applyPickedSvg(uri: Uri?) {
        val text = uri?.let { picked ->
            runCatching {
                context.contentResolver.openInputStream(picked)
                    ?.use { stream -> stream.readBytes().decodeToString() }
            }.getOrNull()
        }
        val paths = text?.let(SvgPathImporter::extractPaths).orEmpty()
        if (paths.isEmpty()) {
            Toast.makeText(
                context,
                R.string.settings_icon_shape_import_empty,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        // Keep the document: extracting only d would discard transforms and fill rules.
        if (!updateIcon(requireNotNull(text))) return
        Toast.makeText(
            context,
            resources.getString(R.string.settings_icon_shape_imported, paths.size),
            Toast.LENGTH_SHORT
        ).show()
    }

    val launchSvgPicker = rememberDocumentPicker(arrayOf("image/svg+xml", "image/*"), ::applyPickedSvg)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_icon_shape_title),
            style = MiuixTheme.textStyles.main
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.settings_icon_shape_desc),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2
        )
        Spacer(modifier = Modifier.height(12.dp))
        TextField(
            value = incomplete ?: value,
            onValueChange = { updateIcon(it) },
            label = stringResource(R.string.settings_icon_shape_label),
            modifier = Modifier.fillMaxWidth().revealOnIme()
        )
        if (incomplete != null) {
            Text(stringResource(R.string.settings_icon_shape_invalid), color = MiuixTheme.colorScheme.error,
                style = MiuixTheme.textStyles.body2)
        }
        Spacer(modifier = Modifier.height(4.dp))
        if (launchSvgPicker != null) {
            BasicComponent(
                title = stringResource(R.string.settings_icon_shape_import),
                titleColor = BasicComponentDefaults.titleColor(
                    color = MiuixTheme.colorScheme.primary
                ),
                onClick = launchSvgPicker
            )
        }
        BasicComponent(
            title = stringResource(R.string.settings_icon_shape_reset),
            titleColor = BasicComponentDefaults.titleColor(
                color = MiuixTheme.colorScheme.primary
            ),
            onClick = { incomplete = null; onReset() }
        )
    }
}

@Composable
private fun ColorPreferenceItem(
    backdrop: LayerBackdrop?,
    title: String,
    color: Int,
    isDark: Boolean,
    followsOtherMode: Boolean,
    sourceColor: Int,
    enabled: Boolean = true,
    description: String? = null,
    highlighted: Boolean = false,
    onHighlight: ((Boolean) -> Unit)? = null,
    onColorChange: (Int, Boolean) -> Unit
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var selectedColor by rememberSaveable { mutableIntStateOf(color) }
    var followingDraft by rememberSaveable { mutableStateOf(followsOtherMode) }
    var hexInput by rememberSaveable { mutableStateOf(formatArgb(color)) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val parsedColor = parseEditorColor(hexInput, selectedColor)
    val followTitle = stringResource(
        if (isDark) R.string.settings_color_follow_light else R.string.settings_color_follow_dark
    )
    val displayedColor = if (followingDraft) sourceColor else selectedColor

    fun dismiss() {
        keyboardController?.hide()
        showDialog = false
    }

    // The row can keep its click handler across palette and day/night changes.
    // Start a new draft from the visible swatch without overwriting live edits.
    val currentColor by rememberUpdatedState(color)
    val currentFollow by rememberUpdatedState(followsOtherMode)
    fun openPicker() {
        selectedColor = currentColor
        followingDraft = currentFollow
        hexInput = formatArgb(currentColor)
        showDialog = true
    }
    val swatch: @Composable () -> Unit = {
        ColorSwatch(color = color, modifier = Modifier.padding(end = 16.dp).size(36.dp))
    }
    if (onHighlight == null) {
        ArrowPreference(
            title = title,
            enabled = enabled,
            summary = if (followsOtherMode) {
                stringResource(R.string.settings_color_follow_summary, formatArgb(color), followTitle)
            } else formatArgb(color),
            startAction = swatch, onClick = ::openPicker
        )
    } else {
        BasicComponent(
            title = title, summary = description, startAction = swatch, onClick = ::openPicker,
            endActions = { Switch(checked = highlighted, onCheckedChange = onHighlight) }
        )
    }

    GlassDialog(
        backdrop = backdrop,
        show = showDialog,
        title = title,
        onDismissRequest = ::dismiss
    ) {
        // The dialog handles IME insets; only the editor scrolls so its actions stay visible.
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (onHighlight == null) SwitchPreference(
                    checked = followingDraft,
                    onCheckedChange = { following ->
                        if (!following) {
                            selectedColor = sourceColor
                            hexInput = formatArgb(sourceColor)
                        }
                        keyboardController?.hide()
                        followingDraft = following
                    },
                    title = followTitle,
                    summary = stringResource(R.string.settings_color_follow_description),
                    insideMargin = PaddingValues(vertical = 8.dp)
                )
                ColorSwatch(
                    color = displayedColor,
                    modifier = Modifier.fillMaxWidth().height(32.dp)
                )
                if (followingDraft) {
                    Text(
                        text = formatArgb(sourceColor),
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                } else {
                    ColorPalette(
                        color = ComposeColor(selectedColor),
                        onColorChanged = { value ->
                            selectedColor = value.toArgb()
                            hexInput = formatArgb(selectedColor)
                        },
                        showPreview = false
                    )
                    GlassTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            val sanitized = sanitizeHexColorInput(raw) ?: return@GlassTextField
                            hexInput = sanitized
                            parseEditorColor(sanitized, selectedColor)?.let { selectedColor = it }
                        },
                        label = stringResource(R.string.settings_color_hex_label),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().revealOnIme()
                    )
                    Text(
                        text = stringResource(
                            if (parsedColor == null) R.string.settings_color_hex_invalid
                            else R.string.settings_color_hex_helper
                        ),
                        color = if (parsedColor == null) MiuixTheme.colorScheme.error
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2
                    )
                }
            }
            DialogActions(
                confirm = stringResource(R.string.settings_confirm),
                enabled = followingDraft || parsedColor != null,
                onCancel = ::dismiss,
                onConfirm = {
                    if (followingDraft) onColorChange(sourceColor, true)
                    else parsedColor?.let { onColorChange(it, false) }
                    dismiss()
                }
            )
        }
    }
}

@Composable
private fun ColorSwatch(color: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(ContinuousRoundedRectangle(10.dp))
            .drawWithCache {
                val tileSize = 6.dp.toPx()
                onDrawBehind {
                    drawRect(ComposeColor(0xFFF2F2F2))
                    val columns = (size.width / tileSize).toInt() + 1
                    val rows = (size.height / tileSize).toInt() + 1
                    for (row in 0 until rows) {
                        for (column in 0 until columns) {
                            if ((row + column) % 2 == 0) {
                                drawRect(
                                    color = ComposeColor(0xFFBDBDBD),
                                    topLeft = Offset(column * tileSize, row * tileSize),
                                    size = Size(tileSize, tileSize)
                                )
                            }
                        }
                    }
                    drawRect(ComposeColor(color))
                }
            }
            .border(1.dp, MiuixTheme.colorScheme.outline, ContinuousRoundedRectangle(10.dp))
    )
}

@Composable
private fun MarginSlider(title: Int, value: Int, onValueChange: (Int) -> Unit) {
    SliderPreferenceItem(
        title = stringResource(title),
        value = value.toFloat(),
        range = 0f..64f,
        step = 1f,
        format = { "${it.roundToInt()} dp" },
        onValueChange = { onValueChange(it.roundToInt()) }
    )
}

@Composable
private fun SliderPreferenceItem(
    title: String,
    value: Int,
    max: Int,
    enabled: Boolean = true,
    onValueChange: (Int) -> Unit
) = SliderPreferenceItem(
    title = title,
    value = value.toFloat(),
    range = 0f..max.toFloat(),
    step = 1f,
    enabled = enabled,
    format = { it.roundToInt().toString() },
    onValueChange = { onValueChange(it.roundToInt()) }
)

@Composable
private fun SliderPreferenceItem(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    enabled: Boolean = true,
    format: (Float) -> String,
    onValueChange: (Float) -> Unit
) {
    val record = LocalSliderEdit.current
    var gesture by remember { mutableStateOf(Any()) }
    SliderPreference(
        title = title,
        enabled = enabled,
        valueText = format(value),
        value = value.coerceIn(range),
        onValueChange = {
            onValueChange(((it / step).roundToInt() * step).coerceIn(range))
            record(gesture)
        },
        onValueChangeFinished = { gesture = Any() },
        valueRange = range,
        modifier = Modifier.semantics { contentDescription = title }
    )
}

@Composable
internal fun Modifier.revealOnIme(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    if (focused) {
        val bottom = WindowInsets.ime.getBottom(LocalDensity.current)
        LaunchedEffect(bottom) {
            if (bottom > 0) requester.bringIntoView()
        }
    }
    return bringIntoViewRequester(requester).onFocusChanged { focused = it.hasFocus }
}

private fun formatArgb(color: Int): String = String.format("#%08X", color)

private fun sanitizeHexColorInput(input: String): String? {
    val trimmed = input.trim()
    val body = trimmed.removePrefix("#")
    if (body.length > 8 || !body.matches(Regex("^[0-9a-fA-F]*$"))) {
        return null
    }
    return trimmed
}

private fun parseEditorColor(input: String, currentColor: Int): Int? {
    val body = input.trim().removePrefix("#")
    val parsed = when (body.length) {
        6, 8 -> runCatching { Color.parseColor("#$body") }.getOrNull()
        else -> null
    } ?: return null
    return if (body.length == 6) {
        (currentColor and 0xFF000000.toInt()) or (parsed and 0xFFFFFF)
    } else {
        parsed
    }
}
