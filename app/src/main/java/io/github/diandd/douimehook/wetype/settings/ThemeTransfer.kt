package io.github.diandd.douimehook.wetype.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.StringRes
import io.github.diandd.douimehook.R
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Profiles

internal object ThemeTransfer {
    // Return a module resource ID. The host context only supplies services and preferences.
    @StringRes
    fun export(context: Context, current: () -> Profiles): Int {
        val text = try {
            ThemeJson.encode(current())
        } catch (_: ThemeJson.TooLarge) {
            return R.string.settings_theme_too_large
        } catch (_: Exception) {
            return R.string.settings_theme_export_failed
        }
        return try {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("DoubaoType 美化配置", text))
            R.string.settings_theme_copied
        } catch (_: Exception) {
            R.string.settings_theme_copy_failed
        }
    }

    // Build both drafts before committing. Only replace the live preview after a successful save.
    @StringRes
    fun importProfiles(
        context: Context, source: String, current: Profiles, prepare: (Profiles) -> (() -> Unit)
    ): Int? {
        if (source.length > ThemeJson.MAX_CHARS) return R.string.settings_theme_too_large
        val profiles = try {
            ThemeJson.decode(source, current)
        } catch (_: ThemeJson.UnsupportedVersion) {
            return R.string.settings_theme_unsupported
        } catch (_: Exception) {
            return R.string.settings_theme_invalid
        }
        val apply = try {
            prepare(profiles)
        } catch (_: Exception) {
            return R.string.settings_theme_invalid
        }
        if (!WeTypeSettings.save(context, profiles)) return R.string.settings_save_failed
        apply()
        return null
    }
}
