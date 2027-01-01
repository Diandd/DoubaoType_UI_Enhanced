package io.github.diandd.douimehook.wetype.hook

import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import kotlin.math.roundToInt

/** Match host rendering tokens only. Nothing here mutates key codes or editor actions. */
internal fun doubaoAppearance(label: String): WeTypeKeyAppearance? {
    fun image(id: String, source: String) = resolveWeTypeKeyAppearance(id, "imageType", "", source)
    return when (label) {
        "\ue310" -> image("shift", "icon_keys_outlinedcapslock")
        "\ue30e" -> image("shift", "icon_keys_capslock")
        "\ue30f" -> image("shift", "icon_keys_capslocked")
        "\ue30b", "\ue316" -> image("delete", "icon_keys_delete")
        "\ue368" -> image("space", "icon_keys_voice")
        "123", "abc", "#+=", "=\\<" -> resolveWeTypeKeyAppearance("num", "normalType", label, "")
        "符号", "符號" -> resolveWeTypeKeyAppearance("symbol", "normalType", label, "")
        else -> {
            // The private-use range contains the host's own toolbar, language and voice icons.
            if (label.isBlank() || label.any { it in '\ue000'..'\uf8ff' || it.isSurrogate() }) null
            else resolveWeTypeKeyAppearance("enter", "normalType", label, "")
        }
    }
}

// The 26-key skin has ten 35.7-unit slots with ~5 units of gutters. A partial
// repaint can start on 123, the language key or a popup with a different width.
internal fun doubaoLetterWidth(boardWidth: Int): Float = boardWidth.coerceAtLeast(0) * .087f

/** Keys, emoji navigation and swipe hints use the same live keyboard width and preference. */
internal fun doubaoKeyRadius(corner: Int, boardWidth: Int, width: Float, height: Float): Float =
    doubaoRadius(WeTypeSettings.keyCornerRadiusToHostUnits(corner), width, height, doubaoLetterWidth(boardWidth))

internal fun doubaoRadius(value: Float, width: Float, height: Float, letterWidth: Float): Float {
    if (width <= 0f || height <= 0f || !letterWidth.isFinite()) return 0f
    return (value * minOf(width, letterWidth) / 92f).coerceIn(0f, minOf(width, height) / 2f)
}

// KeyboardView can keep the portrait configuration after the IME rotates.
// Only trust the geometry on its own for an unmistakably wide keyboard.
internal fun doubaoWideKeyboard(width: Int, height: Int, landscape: Boolean): Boolean =
    width > 0 && height > 0 && (landscape || width >= 3f * height)

// The nine-key rail is drawn before the first normal key. It spans three
// rows, including two gaps of 2 x 2.75 skin units. Use a single row for
// the rail and double-height Enter, even on the first or a partial repaint.
internal fun doubaoLandscapeRadius(
    radius: Float, boardWidth: Int, width: Float, height: Float, railHeight: Float, skinScale: Float
): Float {
    if (radius <= 0f || width <= 0f || height <= 0f) return 0f
    if (boardWidth <= 0) return radius
    val row = if (railHeight > 0f && height > railHeight / 2f) {
        val gap = 5.5f * skinScale
        if (gap > 0f && gap * 2 < railHeight) (railHeight - 2 * gap) / 3f else railHeight / 3f
    } else height
    // Compare one visible row to a standard letter, never to the space
    // bar or the whole symbol rail. At half height allow 25%, at full
    // height 30%. A long key and its neighbours keep the same corners.
    val aspect = row / doubaoLetterWidth(boardWidth)
    val fraction = (.20f + .10f * aspect).coerceIn(.25f, .30f)
    return minOf(radius, minOf(width, height, row) * fraction)
}

internal fun doubaoArgb(value: String): Int? {
    val s = value.trim()
    if (!s.startsWith("rgba(") || !s.endsWith(')')) return null
    val parts = s.substring(5, s.length - 1).split(',').map { it.trim() }
    if (parts.size != 4) return null
    val a = parts[3].toFloatOrNull()?.takeIf { it in 0f..1f } ?: return null
    var rgb = 0
    for (component in parts.take(3)) {
        val b = component.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
        rgb = (rgb shl 8) or b
    }
    return ((255f * a).roundToInt() shl 24) or rgb
}

internal enum class FillRole { KEY_LIGHT, KEY_DARK, KEY_TRANSLUCENT, BRAND, BACKGROUND, SHADOW, BORDER }

internal class DoubaoPalette {
    private val roles = HashMap<Int, FillRole>()

    fun register(name: String, color: Int, skin: String) {
        val role = when (name) {
            "keybutton_bk", "keybutton_func_bk", "keybutton_pushed_bk", "keybutton_func_pushed_bk" ->
                when (skin) {
                    "dark" -> FillRole.KEY_DARK
                    "transparent" -> FillRole.KEY_TRANSLUCENT
                    else -> FillRole.KEY_LIGHT
                }
            "theme_color", "highlight_color" -> FillRole.BRAND
            "default_bk" -> FillRole.BACKGROUND
            "keybutton_white_shadow", "keybutton_gray_shadow" -> FillRole.SHADOW
            "keybutton_func_border" -> FillRole.BORDER
            else -> return
        }
        if (color ushr 24 == 0) return
        roles[color] = role
        // The native color parser can truncate the alpha channel instead of rounding it.
        if ((color ushr 24) in 2..254) roles.putIfAbsent(color - 0x01000000, role)
    }

    fun role(argb: Int): FillRole? = roles[argb]
}

/** The 9-key and number layouts reserve the first column of the keypad
 * for a scrolling list, with a single key below it. In split mode the
 * keypad can occupy either half of a much wider drawing surface. */
internal fun isDoubaoSymbolRail(
    left: Int, top: Int, right: Int, bottom: Int, width: Int, height: Int
): Boolean {
    if (width <= 0 || height <= 0 || left < -width * .02f ||
        top < -height * .03f || top >= height / 2f || bottom > height * 1.03f) return false

    // Both layouts reserve three of the four key rows for the rail. The
    // toolbar above it keeps its height when the user shortens the keyboard.
    val rows = height - top
    val h = (bottom - top).toFloat()
    if (h !in rows * .64f..rows * .81f) return false

    val w = (right - left).toFloat()
    val full = left <= width * .14f && right <= width * .34f && w in width * .085f..width * .225f
    val split = (left <= width * .16f || left.toFloat() in width * .47f..width * .62f) &&
        w in width * .055f..width * .105f
    return full || split
}

/**
 * A popup overlaps underlying glyphs. Use the key fill over the chosen
 * keyboard background, keeping native dark/light labels readable even
 * for transparent skins. The card on the IME itself uses the raw key color.
 */
internal fun doubaoBubbleColor(key: Int, background: Int, dark: Boolean): Int {
    val base = if (dark) 36 else 247
    fun mix(a: Int, b: Int, alpha: Int) = (a * alpha + b * (255 - alpha) + 127) / 255
    fun channel(shift: Int): Int {
        val window = mix((background ushr shift) and 255, base, background ushr 24)
        return mix((key ushr shift) and 255, window, key ushr 24)
    }
    val red = channel(16)
    val green = channel(8)
    val blue = channel(0)
    val luma = (red * 299 + green * 587 + blue * 114) / 1000
    val amount = when {
        dark && luma > 88 -> 88 * 255 / luma
        !dark && luma < 190 -> (255 - 190) * 255 / (255 - luma)
        else -> 255
    }
    fun readable(value: Int) = mix(value, if (dark) 0 else 255, amount)
    return (maxOf(235, key ushr 24) shl 24) or (readable(red) shl 16) or
        (readable(green) shl 8) or readable(blue)
}
