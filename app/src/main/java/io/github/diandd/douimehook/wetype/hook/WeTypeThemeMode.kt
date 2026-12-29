package io.github.diandd.douimehook.wetype.hook

import android.content.res.Configuration
import android.content.res.Resources
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings

/** The default skins use distinct key fill tokens, including manually selected dark mode. */
internal object WeTypeThemeMode {
    @Volatile private var dark: Boolean? = null
    @Volatile private var search = false
    @Volatile private var lastNightMask = Configuration.UI_MODE_NIGHT_UNDEFINED

    fun install() {
        WeTypeSettings.setHostDarkModeProvider {
            if (search) true else dark ?: when (lastNightMask) {
                Configuration.UI_MODE_NIGHT_YES -> true
                Configuration.UI_MODE_NIGHT_NO -> false
                else -> null
            }
        }
    }

    fun syncSystem(configuration: Configuration) {
        val night = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (night == Configuration.UI_MODE_NIGHT_UNDEFINED || night == lastNightMask) return
        val previous = lastNightMask
        lastNightMask = night
        if (previous != Configuration.UI_MODE_NIGHT_UNDEFINED) reset()
    }

    fun reset(configuration: Configuration? = null) {
        val mask = configuration?.uiMode?.and(Configuration.UI_MODE_NIGHT_MASK)
        if (mask != null && mask != Configuration.UI_MODE_NIGHT_UNDEFINED) lastNightMask = mask
        dark = null
        WeTypeWindowHooks.requestThemeRefresh()
    }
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
