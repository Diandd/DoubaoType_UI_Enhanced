package io.github.diandd.douimehook.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.diandd.douimehook.R
import io.github.diandd.douimehook.wetype.settings.ThemeJson
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ThemeImportDialog(show: Boolean, onDismiss: () -> Unit, onImport: (String) -> Int?) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    // Pasted settings can contain large SVGs. Never put them into the saved instance state.
    var source by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }

    fun dismiss() {
        keyboard?.hide()
        onDismiss()
    }

    OverlayDialog(
        show = show,
        title = stringResource(R.string.settings_theme_import),
        summary = stringResource(R.string.settings_theme_summary),
        onDismissRequest = ::dismiss,
        onDismissFinished = {
            source = ""
            error = null
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextField(
                    value = source,
                    onValueChange = { text ->
                        if (text.length > ThemeJson.MAX_CHARS) {
                            error = R.string.settings_theme_too_large
                        } else {
                            source = text
                            error = null
                        }
                    },
                    label = stringResource(R.string.settings_theme_input),
                    useLabelAsPlaceholder = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(
                        text = stringResource(it),
                        color = MiuixTheme.colorScheme.error,
                        style = MiuixTheme.textStyles.body2,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextButton(
                    text = stringResource(R.string.settings_cancel),
                    onClick = ::dismiss,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    text = stringResource(R.string.settings_theme_import_confirm),
                    onClick = {
                        error = onImport(source)
                        if (error == null) {
                            dismiss()
                            Toast.makeText(context, R.string.settings_theme_imported, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = show && source.isNotBlank() && (error == null || error == R.string.settings_save_failed),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
