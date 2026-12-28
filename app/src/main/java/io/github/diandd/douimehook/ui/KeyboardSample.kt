package io.github.diandd.douimehook.ui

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

    data class Key(val title: String, val x: Float, val y: Float, val width: Float, val hint: String = "")

    fun height(rows: Int) = BAR + rows * STEP + 4f

    // Reserve room for the heading, tabs and controls in the actual host window.
    fun rowsFor(keyboardWidth: Float, windowHeight: Float): Int {
        if (keyboardWidth <= 0f) return 0
        val budget = minOf(windowHeight * .40f, windowHeight - 300f) - 20f
        return (4 downTo 1).firstOrNull { height(it) * keyboardWidth / WIDTH <= budget } ?: 0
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

    val keys = layout(composing = true)
    val idleKeys = layout(composing = false)

    private fun layout(composing: Boolean) = buildList {
        fun row(letters: String, hints: String, y: Int) {
            val start = (WIDTH - (letters.length * 35f - 5f)) / 2f
            letters.forEachIndexed { i, letter ->
                add(Key(letter.toString(), start + i * 35f, BAR + STEP * y, LETTER, hints[i].toString()))
            }
        }
        row("QWERTYUIOP", "1234567890", 0)
        row("ASDFGHJKL", "-/:;()~“”", 1)
        val third = BAR + STEP * 2
        add(Key(if (composing) "分词" else "shift", 7.5f, third, ACTION))
        row("ZXCVBNM", "@·#`?!…", 2)
        add(Key("delete.left", WIDTH - 7.5f - ACTION, third, ACTION))
        val last = BAR + STEP * 3
        if (composing) {
            add(Key("123", 7.5f, last, 64f))
            add(Key("，", 76.5f, last, 33f, "。"))
            add(Key("", 114.5f, last, 126f))
            add(Key("中英", 245.5f, last, 33f))
            add(Key("搜索", 283.5f, last, 69f))
        } else {
            add(Key("#+=", 7.5f, last, 43f))
            add(Key("123", 55.5f, last, 36f))
            add(Key("，", 96.5f, last, 30f, "。"))
            add(Key("mic", 131.5f, last, 100f))
            add(Key("中英", 236.5f, last, 33f))
            add(Key("arrow.up", 274.5f, last, 78f))
        }
    }
}
