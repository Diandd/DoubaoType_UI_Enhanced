package io.github.diandd.douimehook.wetype.hook

import kotlin.math.roundToInt

/**
 * Build shortcuts from the actual caps drawn by this keyboard. The view also
 * draws symbols, toolbars and candidate popups, so a screen coordinate alone
 * must never be enough to replace a key. No typed characters are retained.
 */
internal enum class DoubaoBoard { ALPHABET, NUMBERS, OTHER }
internal enum class KeyCaption { NUMBERS, SYMBOLS, BACK, DELETE, SEND, OTHER }
internal enum class KeyCommand { NUMBERS, COMBINED, SYMBOLS, BACK, EMOJI, ENTER, NATIVE, DISABLED }

internal fun keyCaption(text: String): KeyCaption = when (text) {
    "123", "１２３", "?123" -> KeyCaption.NUMBERS
    "符号", "符號", "#+=", "#＋=" -> KeyCaption.SYMBOLS
    "返回", "返回键", "\ue31a", "←", "ABC" -> KeyCaption.BACK
    "\ue30b", "\ue316" -> KeyCaption.DELETE
    "发送", "傳送", "發送", "Send", "send", "↑" -> KeyCaption.SEND
    else -> KeyCaption.OTHER
}

internal data class KeySlot(
    val x: Int, val y: Int, val right: Int, val bottom: Int,
    val action: KeyCommand, val original: DoubaoKeyFaces.Face,
    val visible: Boolean = true
) {
    val width get() = right - x
    val height get() = bottom - y
    fun contains(px: Float, py: Float) = px >= x && px < right && py >= y && py < bottom
}

internal data class KeyOptions(val numberFirst: Boolean, val backLeft: Boolean, val emoji: Boolean)

// The right edge of Space stays fixed. Move punctuation by the exact amount
// taken from Space, leaving room for cursor gestures and voice input.
internal data class EmojiRow(val shift: Float, val symbol: Float, val emoji: Float)

internal fun emojiRow(separate: Boolean, span: Float, gap: Float, letter: Float, space: Float): EmojiRow {
    val spare = (space - 2.5f * letter).coerceAtLeast(0f)
    if (separate) {
        // Two equal function keys plus a letter-wide smiley. On a compact
        // board keep Symbols accessible through the number pad instead.
        val function = minOf(1.25f * letter, (span + spare - letter - 2 * gap) / 2)
        if (function >= 1.125f * letter) {
            return EmojiRow((2 * function + letter + 2 * gap - span).coerceAtLeast(0f), function, letter)
        }
    }
    // WeType's merged row has a 150:95 ratio between 123 and a letter.
    val shift = (letter * (1f + 150f / 95f) + gap - span).coerceIn(0f, spare)
    return EmojiRow(shift, 0f, minOf(letter, (span + shift - gap) / 2f))
}

// The space bar follows 123, optionally with one punctuation key in between.
// Check the neighbouring caps before moving anything on a partial redraw.
private fun List<DoubaoKeyFaces.Face>.spaceAfter(index: Int, letter: Float, width: Int): DoubaoKeyFaces.Face? {
    val numbers = this[index]
    var edge = numbers.right
    for (i in index + 1..index + 2) {
        val key = getOrNull(i) ?: return null
        if (key.caption != KeyCaption.OTHER || key.left < edge || key.left - edge > letter * .5f ||
            !key.contains(key.cx, numbers.cy)) return null
        if (key.width >= 2 * letter) {
            return key.takeIf { it.cx in width * .36f..width * .68f && it.right <= width * .82f }
        }
        edge = key.right
    }
    return null
}

internal fun planKeySlots(
    board: DoubaoBoard, width: Int, height: Int, keys: List<DoubaoKeyFaces.Face>,
    options: KeyOptions, canMoveNative: Boolean = true
): List<KeySlot> {
    if (width <= 0 || height <= 0 || board == DoubaoBoard.OTHER) return emptyList()
    val slots = mutableListOf<KeySlot>()
    fun DoubaoKeyFaces.Face.slot(action: KeyCommand, paint: Boolean = true) =
        KeySlot(left, visualTop, right, visualBottom, action, this, paint)
    val bottom = keys.filter { it.visible && it.cy > height * .76f && it.bottom >= height * .86f }
        .sortedBy { it.left }
    if (bottom.size < 3) return emptyList()
    val first = bottom[0]
    val next = bottom[1]
    if (board == DoubaoBoard.ALPHABET) {
        if (first.left > width * .12f || first.width >= width * .30f) return emptyList()
        val merged = first.caption == KeyCaption.NUMBERS
        val separate = first.caption == KeyCaption.SYMBOLS && next.caption == KeyCaption.NUMBERS
        if (options.emoji && (merged || separate)) {
            val numberIndex = if (merged) 0 else 1
            val last = bottom[numberIndex]
            val gap = (next.left - first.right).coerceIn(1, first.width / 6 + 1)
            val letter = keys.firstOrNull { it.visible && it.cy < height * .46f &&
                it.width in (width * .064f).toInt()..(width * .10f).toInt() &&
                it.height in (first.height * .75f).toInt()..(first.height * 1.25f).toInt() }
                ?.width?.toFloat() ?: doubaoLetterWidth(width)
            val space = if (canMoveNative) bottom.spaceAfter(numberIndex, letter, width) else null
            val row = emojiRow(separate, (last.right - first.left).toFloat(), gap.toFloat(),
                letter, space?.width?.toFloat() ?: 0f)
            val shift = row.shift.roundToInt()
            val emoji = row.emoji.roundToInt()
            if (emoji < width * .045f) return emptyList()
            val end = last.right + shift
            val keepSymbols = row.symbol > 0
            if (keepSymbols) slots += first.slot(KeyCommand.SYMBOLS).copy(right = first.left + row.symbol.roundToInt())
            val start = if (keepSymbols) slots.last().right + gap else first.left
            val action = if (merged && !options.numberFirst) KeyCommand.COMBINED else KeyCommand.NUMBERS
            slots += (if (keepSymbols) last else first).slot(action).copy(x = start, right = end - emoji - gap)
            slots += last.slot(KeyCommand.EMOJI).copy(x = end - emoji, right = end)
            if (space != null && shift > 0) {
                val mark = bottom[numberIndex + 1]
                if (mark !== space) slots += mark.slot(KeyCommand.NATIVE).copy(
                    x = mark.left + shift, right = mark.right + shift)
                slots += space.slot(KeyCommand.NATIVE).copy(x = space.left + shift)
            }
        } else if (merged && options.numberFirst) {
            slots += first.slot(KeyCommand.NUMBERS, false)
        }
    } else {
        // Some 26-key layouts already have Back in the left corner. Keep those intact.
        if (options.backLeft && first.caption == KeyCaption.SYMBOLS &&
            next.caption == KeyCaption.BACK && first.left < width * .12f) {
            slots += first.slot(KeyCommand.BACK)
            slots += next.slot(KeyCommand.SYMBOLS)
        }
        if (options.emoji) {
            val enter = keys.firstOrNull { it.visible &&
                isDoubaoTallAction(it.left, it.top, it.right, it.bottom, width, height) } ?: return slots
            // The number pad includes a variable-height toolbar. In a short
            // layout even the centre of 6 can fall below 46% of the view.
            // Split Enter at the measured gap between 9 and the decimal key.
            val neighbor = bottom.lastOrNull { it.right <= enter.left && it.height < enter.height * .65f }
                ?: return slots
            val top = keys.firstOrNull {
                it.visible && it.cx >= neighbor.left && it.cx < neighbor.right &&
                    it.cy > enter.top && it.bottom <= neighbor.top &&
                    it.height.toFloat() in (neighbor.height * .75f)..(neighbor.height * 1.25f)
            } ?: return slots
            if (top.visualBottom <= enter.visualTop || neighbor.visualTop >= enter.visualBottom ||
                top.visualBottom >= neighbor.visualTop) return slots
            slots += enter.slot(KeyCommand.EMOJI).copy(bottom = top.visualBottom)
            slots += enter.slot(KeyCommand.ENTER).copy(y = neighbor.visualTop)
        }
    }
    return slots
}

// Assign the gap between two new caps to the nearest one. Falling through
// the gap to the original two-row Enter could otherwise send a message.
internal fun List<KeySlot>.slotAt(face: DoubaoKeyFaces.Face?, x: Float, y: Float): KeySlot? {
    // A shifted cap may cross a gap in the original row.
    if (face == null) return firstOrNull { it.contains(x, y) }
    if (none { it.original === face }) return null
    var best: KeySlot? = null
    var distance = Float.POSITIVE_INFINITY
    for (slot in this) {
        if (slot.contains(x, y)) return slot
        val d = maxOf(slot.x - x, x - slot.right, slot.y - y, y - slot.bottom)
        if (d < distance) {
            best = slot
            distance = d
        }
    }
    return best
}

internal fun isTrailingAction(key: DoubaoKeyFaces.Face, width: Int, height: Int): Boolean =
    key.right > width * .85f && key.bottom > height * .86f && key.width > width * .095f &&
        key.caption != KeyCaption.DELETE && key.cy > height * .60f

// With separate comma and period keys, the language switch also reaches
// the send region. Only decide after the host has drawn the complete row.
internal fun DoubaoKeyFaces.isSendKey(key: DoubaoKeyFaces.Face, width: Int, height: Int) =
    isTrailingAction(key, width, height) && visibleFaces.none {
        it.visible && it.left >= key.right && key.cy >= it.top && key.cy < it.bottom
    }

internal fun suppressEmptySend(
    sendAction: Boolean, disabledArrow: Boolean, composing: Boolean, empty: Boolean
): Boolean = (sendAction || disabledArrow) && !composing && empty
