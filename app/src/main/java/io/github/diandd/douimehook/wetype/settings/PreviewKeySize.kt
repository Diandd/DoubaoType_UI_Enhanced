package io.github.diandd.douimehook.wetype.settings

import android.content.Context
import android.content.res.Configuration
import java.io.File
import kotlin.math.roundToInt

/** Last visible one-row key cap. Preview dimensions are local to this device, never exported. */
internal data class PreviewKeySize(val heightDp: Int, val boardDp: Int) {
    // Use the same proportions as the phone. A wide or split board is still
    // shown as a single phone-sized keyboard in the settings card.
    fun units(height: Float = heightDp.toFloat()): Float =
        (height * 360f / boardDp.coerceIn(320, 440)).coerceIn(24f, 72f)

    companion object {
        private const val PREFS = "douime_preview_size"
        val fallback = PreviewKeySize(44, 360)

        // Doubao's KeyboardInputMode is the selected layout. The active JNI
        // keyboard can instead be a temporary number, symbol or emoji panel.
        fun selectedLayout(context: Context): SwipeLayout {
            val host = context.applicationContext ?: context
            val file = File(host.applicationInfo.dataDir, "shared_prefs/${host.packageName}_preferences.xml")
            val mode = runCatching { HostPreferencesFile(file).readHostInt("input_mode") }.getOrNull()
            return layoutForMode(mode)
        }

        fun layoutForMode(mode: Int?): SwipeLayout = when (mode) {
            null, 1 -> SwipeLayout.PINYIN9 // PY9 is Doubao's default
            5 -> SwipeLayout.STROKE
            6 -> SwipeLayout.WUBI
            else -> SwipeLayout.LETTERS // PY26, English and double pinyin
        }

        fun fromPixels(keyHeight: Int, boardWidth: Int, density: Float): PreviewKeySize? {
            if (!density.isFinite() || density <= 0f) return null
            val height = (keyHeight / density).roundToInt()
            val width = (boardWidth / density).roundToInt()
            return if (height in 20..90 && width >= 200) PreviewKeySize(height, width) else null
        }

        private fun slot(config: Configuration): String {
            val wide = config.smallestScreenWidthDp >= 600
            return "screen_${config.orientation}_$wide"
        }

        // Only the keyboard process writes. The settings Activity runs in :Setting,
        // so read the XML rather than a potentially stale SharedPreferences instance.
        fun read(context: Context): PreviewKeySize? = runCatching {
            val file = File(context.applicationInfo.dataDir, "shared_prefs/$PREFS.xml")
            if (!file.exists()) return null
            val values = HostPreferencesFile(file).read()
            val key = slot(context.resources.configuration)
            fromPixels(values[key] as? Int ?: return null, values[key + "_width"] as? Int ?: return null, 1f)
        }.getOrNull()
    }

    fun rememberInHost(context: Context) {
        val key = slot(context.resources.configuration)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (heightDp == prefs.getInt(key, 0) && boardDp == prefs.getInt(key + "_width", 0)) return
        prefs.edit().putInt(key, heightDp).putInt(key + "_width", boardDp).apply()
    }
}
