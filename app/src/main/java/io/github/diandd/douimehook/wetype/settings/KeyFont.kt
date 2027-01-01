package io.github.diandd.douimehook.wetype.settings

import java.io.Serializable

enum class KeyFontMode { SF_PRO, SYSTEM, CUSTOM }

/** The last local font stays available when switching back to a built-in face. */
data class KeyFont(
    val mode: KeyFontMode = KeyFontMode.SF_PRO,
    val fileId: String = "",
    val label: String = ""
) : Serializable {
    init {
        require(fileId.isEmpty() || isFileId(fileId))
        require(mode != KeyFontMode.CUSTOM || fileId.isNotEmpty())
    }

    // A theme may reference a local font, but never contains its bytes, URI or file name.
    fun exportValue(): String = if (mode == KeyFontMode.CUSTOM) fileId else mode.name

    fun importValue(value: String): KeyFont = when (value) {
        KeyFontMode.SF_PRO.name -> copy(mode = KeyFontMode.SF_PRO)
        KeyFontMode.SYSTEM.name -> copy(mode = KeyFontMode.SYSTEM)
        else -> KeyFont(KeyFontMode.CUSTOM, value, if (value == fileId) label else "")
    }

    companion object {
        fun isFileId(value: String) = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
    }
}
