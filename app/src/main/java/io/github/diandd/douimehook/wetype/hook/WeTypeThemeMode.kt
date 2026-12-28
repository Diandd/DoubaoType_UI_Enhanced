package io.github.diandd.douimehook.wetype.hook

import android.content.res.Configuration
import android.content.res.Resources
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings

/** The default skins use distinct key fill tokens, including manually selected dark mode. */
internal object WeTypeThemeMode {
    @Volatile private var dark: Boolean? = null
    @Volatile private var search = false
    fun install() {
        WeTypeSettings.setHostDarkModeProvider { if (search) true else dark }
    }
    fun reset() { dark = null }
    fun observe(mode: Boolean?) {
        if (mode != null && dark != mode) {
            dark = mode
            WeTypeWindowHooks.requestThemeRefresh()
        }
    }
    fun isPreferredDarkMode(resources: Resources): Boolean = dark ?:
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    fun updateColorOsSearchSkin(useDark: Boolean, configuration: Configuration? = null) {
        search = useDark
    }
}
