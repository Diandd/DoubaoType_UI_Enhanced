package io.github.diandd.douimehook.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.diandd.douimehook.R
import io.github.diandd.douimehook.revealOnIme
import io.github.diandd.douimehook.wetype.graphics.SwipePainter
import io.github.diandd.douimehook.wetype.settings.SwipeAction
import io.github.diandd.douimehook.wetype.settings.SwipeBinding
import io.github.diandd.douimehook.wetype.settings.SwipeLayout
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ShortcutIcon(action: SwipeAction?, tint: Color, modifier: Modifier = Modifier) {
    val path = remember(action) { requireNotNull(SwipePainter.iconPath(action)).asComposePath() }
    Canvas(modifier) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            drawPath(path, tint, style = Stroke(2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun LayoutIcon(layout: SwipeLayout, modifier: Modifier) {
    val label = when (layout) {
        SwipeLayout.LETTERS -> "ABC"
        SwipeLayout.PINYIN9 -> "拼"
        SwipeLayout.NUMBERS -> "123"
        SwipeLayout.WUBI -> "五"
        SwipeLayout.STROKE -> "丿"
    }
    val color = MiuixTheme.colorScheme.onSurface
    Box(modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = .09f)),
        contentAlignment = Alignment.Center) {
        Text(label, color = color, style = if (label.length == 1) MiuixTheme.textStyles.main
            else MiuixTheme.textStyles.body2, maxLines = 1)
    }
}

@Composable
internal fun ShortcutDialog(
    backdrop: LayerBackdrop?, key: String, binding: SwipeBinding?,
    onDismiss: () -> Unit, onBind: (SwipeBinding?) -> Unit
) {
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    var custom by rememberSaveable(key) { mutableStateOf(binding?.action == SwipeAction.TEXT) }
    var selected by rememberSaveable(key) { mutableStateOf(binding?.action?.takeUnless { it == SwipeAction.TEXT }) }
    var text by rememberSaveable(key) { mutableStateOf(binding?.text.orEmpty()) }
    val keyboard = LocalSoftwareKeyboardController.current
    var show by remember { mutableStateOf(true) }
    fun dismiss() {
        keyboard?.hide()
        show = false
    }

    GlassDialog(
        backdrop = backdrop, show = show,
        title = stringResource(R.string.settings_shortcuts_title, key),
        onDismissRequest = ::dismiss, onDismissFinished = onDismiss
    ) {
        Column(Modifier.fillMaxWidth()) {
            GlassSegmentedTabRow(
                tabs = listOf(stringResource(R.string.settings_shortcuts_actions),
                    stringResource(R.string.settings_shortcuts_custom)),
                selectedIndex = if (custom) 1 else 0,
                onSelect = {
                    custom = it == 1
                    if (!custom) keyboard?.hide()
                },
                modifier = Modifier.fillMaxWidth(), height = 42.dp,
                backdrop = backdrop ?: rememberLayerBackdrop(),
                surfaceAlpha = if (backdrop == null) 0f else 1f
            )
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val colors = MiuixTheme.colorScheme
                if (custom) {
                    Text(stringResource(R.string.settings_shortcuts_custom_tip, key),
                        style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
                    GlassTextField(
                        value = text,
                        onValueChange = { if (it.length <= SwipeBinding.MAX_LENGTH) text = it },
                        label = stringResource(R.string.settings_shortcuts_text),
                        useLabelAsPlaceholder = true, singleLine = true,
                        modifier = Modifier.fillMaxWidth().revealOnIme()
                    )
                    Text(
                        text = "${text.length} / ${SwipeBinding.MAX_LENGTH}",
                        modifier = Modifier.align(Alignment.End),
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2
                    )
                } else {
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        @Composable
                        fun choices(vararg actions: SwipeAction?) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                actions.forEach { action ->
                                    val active = selected == action
                                    val tint = if (active) colors.onPrimary else colors.onSurface
                                    val title = action?.title(chinese) ?: stringResource(R.string.settings_shortcuts_none)
                                    BoxWithConstraints(
                                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                            .background(if (active) colors.primary else colors.onSurface.copy(alpha = .06f))
                                            .selectable(active, role = Role.RadioButton) { selected = action }
                                            .heightIn(min = 46.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val stacked = action != null && (maxWidth < 86.dp || !chinese ||
                                            LocalConfiguration.current.fontScale > 1.15f)
                                        @Composable fun content() {
                                            ShortcutIcon(action, tint, Modifier.size(19.dp))
                                            Text(title, style = MiuixTheme.textStyles.body2, color = tint,
                                                textAlign = TextAlign.Center)
                                        }
                                        if (stacked) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
                                        } else {
                                            Row(verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
                                        }
                                    }
                                }
                            }
                        }
                        @Composable
                        fun group(label: Int) {
                            Text(stringResource(label), modifier = Modifier.padding(top = 4.dp),
                                style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
                        }
                        group(R.string.settings_shortcuts_edit_group)
                        choices(SwipeAction.CUT, SwipeAction.COPY, SwipeAction.PASTE)
                        choices(SwipeAction.SELECT_ALL, SwipeAction.UNDO, SwipeAction.REDO)
                        group(R.string.settings_shortcuts_cursor_group)
                        choices(SwipeAction.HOME, SwipeAction.END)
                        group(R.string.settings_shortcuts_open_group)
                        choices(SwipeAction.CLIPBOARD, SwipeAction.EMOJI, SwipeAction.PHRASES)
                        Spacer(Modifier.height(2.dp))
                        choices(null)
                    }
                }
            }
            DialogActions(
                confirm = stringResource(R.string.settings_confirm),
                enabled = show && (!custom || SwipeBinding.validText(text)),
                onCancel = ::dismiss,
                onConfirm = {
                    onBind(if (custom) SwipeBinding(SwipeAction.TEXT, text) else selected?.let { SwipeBinding(it) })
                    dismiss()
                }
            )
        }
    }
}
