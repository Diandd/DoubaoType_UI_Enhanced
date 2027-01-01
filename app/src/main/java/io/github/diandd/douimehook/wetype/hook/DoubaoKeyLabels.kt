package io.github.diandd.douimehook.wetype.hook

import kotlin.math.abs
import kotlin.math.roundToInt

// These are the primary captions of ButtonChar in the 9-key layout. In
// particular ABC uses the same font and tracking as DEF, not a page switch.
private val groups = setOf("ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
private val functions = setOf("分词", "分詞", "重输", "重輸", "空格", "通配")
private val strokes = setOf("一", "丶", "丨", "丿")

internal enum class DoubaoLabel {
    LETTER, LOWER, GROUP, DIGIT, FUNCTION, SYMBOL, HINT, PAIRED_MARK
}

// The host centers the font box, which can be noticeably taller on one
// side than the ink (especially for a dot). Keep each option in its own slot.
internal fun doubaoTipOffset(
    height: Int, fontTop: Int, fontBottom: Int, inkTop: Int, inkBottom: Int
): Int {
    if (height <= 0 || inkBottom <= inkTop || inkBottom - inkTop > height) return 0
    val baseline = height / 2 - (fontTop + fontBottom) / 2
    val shift = (height * .5f - baseline - (inkTop + inkBottom) * .5f).roundToInt()
    return if (abs(shift) <= height * .4f) shift else 0
}

internal fun doubaoLabel(
    text: String, boxWidth: Float, boxHeight: Float, offsetX: Float, offsetY: Float, em: Float
): DoubaoLabel? {
    // Dimensions and offsets are fractions of the actual key, not the screen.
    // The digit in a corner of a T9 key has its own alignment and slot.
    if (boxWidth !in .55f..1.55f || boxHeight !in .12f..1.45f ||
        abs(offsetX) > .20f || em !in .065f..1.2f) return null
    if (offsetY < -.17f || boxHeight <= .60f && offsetY < 0f) {
        if (offsetY >= -.10f || text.length != 1) return null
        return if (isDoubaoPunctuation(text) && em > .29f) DoubaoLabel.PAIRED_MARK
            else DoubaoLabel.HINT
    }
    // The shared comma/period key uses an inset lower box. The number
    // pad's standalone decimal point fills a whole key.
    if (isDoubaoPunctuation(text) && (boxHeight < .96f || offsetY > .10f)) {
        return DoubaoLabel.PAIRED_MARK
    }
    if (abs(offsetY) > .26f || boxHeight < .40f) return null
    return when {
        text in groups -> DoubaoLabel.GROUP
        text in functions || text == "@#" -> DoubaoLabel.FUNCTION
        text in strokes -> DoubaoLabel.SYMBOL
        text.length != 1 -> null
        text[0] in 'A'..'Z' -> DoubaoLabel.LETTER
        text[0] in 'a'..'z' -> DoubaoLabel.LOWER
        text[0] in '0'..'9' -> DoubaoLabel.DIGIT
        !text[0].isLetterOrDigit() && !text[0].isISOControl() -> DoubaoLabel.SYMBOL
        else -> null
    }
}

// Reserve a single hint band across the row, including tall brackets and @.
internal const val DOUBAO_HINT_HEIGHT = .16f
internal const val DOUBAO_HINT_WIDTH = .43f

private fun letterEmLimit(height: Float, width: Float) = minOf(height * .445f, width * .62f)

// Limit the painted area, not the font's em square. A fallback CJK glyph can
// be substantially taller than a Latin capital at the same nominal size.
internal fun doubaoLabelSize(
    kind: DoubaoLabel, size: Int, scale: Float, width: Int, height: Int,
    inkWidth: Int, inkHeight: Int
): Int {
    if (width <= 0 || height <= 0 || inkWidth <= 0 || inkHeight <= 0 ||
        size <= 0 || !scale.isFinite() || scale <= 0f) return size
    val maxSize = when (kind) {
        DoubaoLabel.LETTER, DoubaoLabel.LOWER -> letterEmLimit(height.toFloat(), width.toFloat()) / scale
        DoubaoLabel.GROUP -> height * .35f / scale
        DoubaoLabel.FUNCTION -> size * (height * .262f / inkHeight)
        DoubaoLabel.SYMBOL -> size * (height * .35f / inkHeight)
        DoubaoLabel.DIGIT -> size * (height * .33f / inkHeight)
        DoubaoLabel.HINT -> size * (height * DOUBAO_HINT_HEIGHT / inkHeight)
        DoubaoLabel.PAIRED_MARK -> return size
    }
    val maxWidth = when (kind) {
        DoubaoLabel.GROUP, DoubaoLabel.FUNCTION -> .80f
        DoubaoLabel.HINT -> DOUBAO_HINT_WIDTH
        else -> .72f
    }
    return minOf(maxSize, size * (width * maxWidth / inkWidth)).roundToInt().coerceIn(1, size)
}

// For the right-hand two-row action, prefer a measured neighbour. During
// partial redraws the action may be the first or only known face.
internal fun DoubaoKeyFaces.referenceHeight(key: DoubaoKeyFaces.Face, panelHeight: Int): Float {
    val h = key.height.toFloat()
    if (panelHeight <= 0) return key.visualHeight.toFloat()
    val above = at(key.cx, key.top - h * .25f)
    if (above != null && above.height.toFloat() in (h * .38f)..(h * .58f)) return above.visualHeight.toFloat()
    return if (h >= panelHeight * .37f || h >= panelHeight * .30f && h > key.width * 1.18f) {
        h * .47f - key.insetY * 2
    } else key.visualHeight.toFloat()
}

// A single slot may also contain a pair of punctuation marks or three dots.
// Leave syllables, URLs, the customize button and its icon to the host.
internal fun isDoubaoRailMark(
    text: String, width: Float, height: Float, offsetX: Float, centerY: Float
): Boolean = width in .70f..1.25f && height in .15f..0.31f && abs(offsetX) <= .15f &&
    centerY in 0f..1f && text.isNotEmpty() && text.none {
        it.isLetterOrDigit() || it.isWhitespace() || it.isISOControl() || it.isSurrogate() || it in '\ue000'..'\uf8ff'
    }

// The host clips the top and bottom of the list *after* laying out the
// items. Center the ink between the divider and the visible cap edge.
// Fade out the correction as the cell scrolls offscreen so its label can
// move past the edge instead of sticking to it.
internal fun doubaoRailCenter(top: Int, bottom: Int, railTop: Int, railBottom: Int): Float {
    val center = (top + bottom) * .5f
    val clipped = (railTop - top).coerceAtLeast(0) - (bottom - railBottom).coerceAtLeast(0)
    val limit = minOf(center - railTop, railBottom - center).coerceAtLeast(0f)
    return center + clipped.toFloat().coerceIn(-limit, limit) * .5f
}

// A two-row action can exceed the single-key height limit on a stretched
// keyboard. Only accept the narrow trailing column used by the 9-key layouts.
internal fun isDoubaoTallAction(left: Int, top: Int, right: Int, bottom: Int, width: Int, height: Int): Boolean {
    if (width <= 0 || height <= 0) return false
    val w = (right - left).toFloat() / width
    val h = (bottom - top).toFloat() / height
    return w in .105f..0.23f && h in .30f..0.54f && right in (width * .86f).toInt()..width &&
        top >= height * .32f && bottom <= height
}

// Give a swipe hint extra room without centering the whole pair. A standalone
// letter keeps its original baseline and a double legend drops by half a gap.
private const val SWIPE_LETTER_DROP = .055f
internal fun doubaoLineCenter(
    kind: DoubaoLabel, text: String, height: Float, width: Float, hostOffset: Float,
    keyboardWidth: Float, hasSwipeHint: Boolean = false
): Float {
    if (height <= 0f || width <= 0f) return 0f
    val drop = height * SWIPE_LETTER_DROP
    return when (kind) {
        DoubaoLabel.LETTER, DoubaoLabel.LOWER ->
            if (hasSwipeHint || hostOffset > height * .022f) drop else 0f
        DoubaoLabel.HINT -> {
            // Preserve the standalone 0 on a wide space key.
            if (text == "0" && width > height * 1.5f && width > keyboardWidth * .20f) return hostOffset
            // SF capitals occupy about 72% of the em. Center the hint between
            // the top edge and the cap line, leaving equal padding on both sides.
            val halfCap = letterEmLimit(height, width) * .36f
            (drop - height * .5f - halfCap) * .5f
        }
        DoubaoLabel.PAIRED_MARK -> {
            // The Chinese key has a taller lower comma. Its English counterpart
            // has the comma on top. Balance the shorter dot against it.
            val unit = minOf(height, width * 1.40f)
            val middle = if (text == "。" || text == "，") -.025f else .015f
            (middle + if (hostOffset < -height * .1f) -.155f else .155f) * unit
        }
        else -> 0f
    }
}
