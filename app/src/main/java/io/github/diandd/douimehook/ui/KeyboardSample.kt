package io.github.diandd.douimehook.ui

import io.github.diandd.douimehook.wetype.hook.emojiRow
import io.github.diandd.douimehook.wetype.settings.SwipeLayout

/** Geometry is in a 360-unit keyboard, scaled with the actual preview width. */
internal object KeyboardSample {
    const val WIDTH = 360f
    const val BAR = 65f
    const val HEIGHT = 36f
    const val STEP = 43f
    const val LETTER = 30f
    const val ACTION = 44f
    const val PINYIN = "ni’hao"
    const val FIRST_WORD = "你好"
    const val FIRST_WIDTH = 52f
    const val WORD_SIZE = 16f
    const val DIVIDER = 318f
    val alternatives = listOf("你好呀", "你好啊", "你好吗")

    // Doubao 1.5.11 idle bar: fixed end buttons and a leading group in the scrollable middle.
    const val BUTTON = 30f
    const val SPEECH = 104f
    class ToolbarLayout(inset: Float) {
        private val edge = inset.coerceIn(12f, 50f)
        private val gap = minOf(12f, (WIDTH - 2 * edge - BUTTON * 4 - SPEECH) / 4)
        val logo = edge + BUTTON / 2
        val speech = logo + BUTTON / 2 + gap + SPEECH / 2
        val emoji = speech + SPEECH / 2 + gap + BUTTON / 2
        val organize = emoji + gap + BUTTON
        val hide = WIDTH - logo
    }

    data class Key(val title: String, val x: Float, val y: Float, val width: Float, val hint: String = "", val span: Int = 1)

    fun height(rows: Int, keyHeight: Float = HEIGHT) = BAR + rows * (STEP + keyHeight - HEIGHT) + 4f

    // Reserve room for the heading, tabs and controls in the actual host window.
    fun rowsFor(keyboardWidth: Float, windowHeight: Float, keyHeight: Float = HEIGHT): Int {
        if (keyboardWidth <= 0f) return 0
        val budget = minOf(windowHeight * .40f, windowHeight - 300f) - 20f
        return (4 downTo 1).firstOrNull { height(it, keyHeight) * keyboardWidth / WIDTH <= budget } ?: 0
    }

    // Both sliders use the same origin, with independent offsets for the pill and the pinyin text.
    fun start(margin: Int, safeInset: Float = 0f) = maxOf(safeInset, 10f + margin.coerceIn(0, 64))

    // Reserve room for three full-width characters and the gap on each side.
    fun wordCenters(firstLeft: Float, divider: Float): List<Float> {
        val start = firstLeft + FIRST_WIDTH
        val space = (divider - start).coerceAtLeast(0f)
        val count = minOf(alternatives.size, (space / (3f * WORD_SIZE + 14f)).toInt())
        return List(count) { i -> start + (i + .5f) * space / count }
    }

    // The number pad has two narrower outer columns. Only the commands change slots.
    fun numberPadRow(backLeft: Boolean, symbols: String): List<Key> {
        val edge = 7.5f
        val gap = 5.5f
        val side = 59f
        val middle = (WIDTH - 2 * (edge + side) - 4 * gap) / 3
        val first = if (backLeft) "arrow.left" else symbols
        val second = if (backLeft) symbols else "arrow.left"
        var x = edge
        return listOf(first, second, "0", ".", "arrow.up").mapIndexed { index, title ->
            val width = if (index == 0 || index == 4) side else middle
            Key(title, x, 0f, width).also { x += width + gap }
        }
    }

    fun grid(layout: SwipeLayout, backLeft: Boolean, emoji: Boolean): List<Key> = buildList {
        val digits = layout == SwipeLayout.NUMBERS
        val columns = numberPadRow(digits && backLeft, "#+=")
        fun cell(row: Int, col: Int, title: String, span: Int = 1, hint: String = "") {
            val key = columns[col]
            add(key.copy(title = title, y = BAR + STEP * row, span = span, hint = hint))
        }
        cell(0, 0, "rail", 3)
        for (row in 0..2) {
            for (col in 0..2) {
                val id = row * 3 + col
                cell(row, col + 1, layout.cells[id], hint = if (digits) "" else (id + 1).toString())
            }
            when (row) {
                0 -> cell(row, 4, "delete.left")
                1 -> cell(row, 4, if (digits) "空格" else "return")
                else -> if (digits && emoji) cell(row, 4, "face.smiling") else cell(row, 4, "arrow.up", 2)
            }
        }
        if (digits) {
            for (i in 0..3) cell(3, i, columns[i].title)
            if (emoji) cell(3, 4, "arrow.up")
        } else {
            cell(3, 0, "#+=")
            val edge = columns[1].x
            val side = 41f
            cell(3, 1, "123")
            this[lastIndex] = last().copy(width = side)
            add(Key("", edge + side + 5.5f, BAR + 3 * STEP, columns[4].x - edge - 2 * side - 16.5f))
            add(Key("中英", columns[4].x - 5.5f - side, BAR + 3 * STEP, side))
        }
    }

    val keys = layout(composing = true)
    val idleKeys = layout(composing = false)

    fun forPreview(toolbar: Boolean, emojiKey: Boolean, type: SwipeLayout = SwipeLayout.LETTERS): List<Key> = when {
        type == SwipeLayout.WUBI -> layout(composing = !toolbar, emoji = emojiKey, wubi = true)
        emojiKey -> layout(composing = !toolbar, emoji = true)
        toolbar -> idleKeys
        else -> keys
    }

    private fun layout(composing: Boolean, emoji: Boolean = false, wubi: Boolean = false) = buildList {
        fun row(letters: String, hints: String, y: Int) {
            val start = (WIDTH - (letters.length * 35f - 5f)) / 2f
            letters.forEachIndexed { i, letter ->
                add(Key(letter.toString(), start + i * 35f, BAR + STEP * y, LETTER, hints[i].toString()))
            }
        }
        row("QWERTYUIOP", "1234567890", 0)
        row("ASDFGHJKL", "-/:;()~“”", 1)
        val third = BAR + STEP * 2
        add(Key(if (wubi) "拼音" else if (composing) "分词" else "shift", 7.5f, third, ACTION))
        row("ZXCVBNM", "@·#`?!…", 2)
        add(Key("delete.left", WIDTH - 7.5f - ACTION, third, ACTION))
        val last = BAR + STEP * 3
        val gap = 5f
        val span = if (composing) 64f else 84f
        val space = if (composing) 126f else 100f
        val layout = if (emoji) emojiRow(!composing, span, gap, LETTER, space) else null
        val shift = layout?.shift ?: 0f
        if (layout != null) {
            val smile = 7.5f + span + shift - layout.emoji
            val start = if (layout.symbol > 0f) {
                add(Key("#+=", 7.5f, last, layout.symbol))
                7.5f + layout.symbol + gap
            } else 7.5f
            add(Key("123", start, last, smile - gap - start))
            add(Key("face.smiling", smile, last, layout.emoji))
        } else if (composing) {
            add(Key("123", 7.5f, last, span))
        } else {
            add(Key("#+=", 7.5f, last, 43f))
            add(Key("123", 55.5f, last, 36f))
        }
        if (composing) {
            add(Key("，", 76.5f + shift, last, 33f, "。"))
            add(Key("", 114.5f + shift, last, space - shift))
            add(Key("中英", 245.5f, last, 33f))
            add(Key("搜索", 283.5f, last, 69f))
        } else {
            add(Key("，", 96.5f + shift, last, 30f, "。"))
            add(Key("mic", 131.5f + shift, last, space - shift))
            add(Key("中英", 236.5f, last, 33f))
            add(Key("arrow.up", 274.5f, last, 78f))
        }
    }
}
