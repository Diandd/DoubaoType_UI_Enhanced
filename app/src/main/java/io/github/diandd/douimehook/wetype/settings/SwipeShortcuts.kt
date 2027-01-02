package io.github.diandd.douimehook.wetype.settings

import java.io.Serializable

enum class WideNineMode { DEFAULT, SPLIT, SINGLE }

/** Key identities are local to a layout. The nine-key layouts number their
 * cells in reading order, independently of up-swipe digits and language. */
enum class SwipeLayout(val cells: List<String> = emptyList()) {
    LETTERS,
    PINYIN9(listOf("@#", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")),
    NUMBERS(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", ".")),
    WUBI,
    STROKE(listOf("一", "丨", "丿", "丶", "折", "通配", "@#", "：", "；"));

    val grid get() = cells.isNotEmpty()
    val keys = when {
        !grid -> ('A'..'Z').toList()
        cells.size == 9 -> ('1'..'9').toList()
        else -> cells.map { it.single() }
    }

    fun label(key: Char) = if (grid) cells[keys.indexOf(key)] else key.toString()

    fun keyFor(label: String): Char? {
        if (!grid) return label.singleOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }
        val caption = if (this == STROKE) when (label) {
            "\ue37d" -> "折"
            ":" -> "："
            ";" -> "；"
            else -> label
        } else label
        return keys.getOrNull(cells.indexOf(caption))
    }

    companion object {
        val additional = entries.filter { it != LETTERS }
        fun fromHost(name: String?): SwipeLayout? = when (name) {
            "kPinyin26", "kEnglish26" -> LETTERS
            "kPinyin9" -> PINYIN9
            "kNumber", "kNumberFrom26" -> NUMBERS
            "kWubi" -> WUBI
            "kStroke" -> STROKE
            else -> null
        }
    }
}

enum class SwipeHint { AUTO, ICON, TEXT, LINE, HIDDEN }

enum class SwipeAction(val zh: String, val en: String, val shortZh: String = zh, val shortEn: String = en) {
    SELECT_ALL("全选", "Select all", shortEn = "All"),
    // Derived at runtime. Both scopes share a key, but have separate labels, icons and accents.
    CUT_ALL("全剪切", "Cut all"), COPY_ALL("全复制", "Copy all"),
    CUT("剪切", "Cut"), COPY("复制", "Copy"), PASTE("粘贴", "Paste"),
    UNDO("撤销", "Undo"), REDO("重做", "Redo"),
    CLIPBOARD("剪贴板", "Clipboard", shortEn = "Clip"),
    EMOJI("表情", "Emoji"), PHRASES("常用语", "Phrases", shortEn = "Text"),
    HOME("移至行首", "Line start", "行首", "Home"),
    END("移至行尾", "Line end", "行尾", "End"),
    TEXT("自定义文字", "Custom text", "文字", "Text");

    val wholeField get() = this == CUT_ALL || this == COPY_ALL
    fun title(chinese: Boolean) = if (chinese) zh else en
}

data class SwipeBinding(val action: SwipeAction, val text: String = "") : Serializable {
    init {
        if (action == SwipeAction.TEXT) require(validText(text)) else require(text.isEmpty())
    }

    fun encode() = if (action == SwipeAction.TEXT) "TEXT:" + text else action.name

    // Resolve the available space first. A text binding replaces the generic T
    // only when the key can show a caption, leaving line and hidden modes intact.
    fun hintMode(resolved: SwipeHint) =
        if (action == SwipeAction.TEXT && resolved == SwipeHint.ICON) SwipeHint.TEXT else resolved

    fun hint(chinese: Boolean) = text.ifEmpty { if (chinese) action.shortZh else action.shortEn }

    fun prompt(chinese: Boolean) = text.ifEmpty { action.title(chinese) }

    fun forWholeField(): SwipeBinding = when (action) {
        SwipeAction.CUT -> cutAll
        SwipeAction.COPY -> copyAll
        else -> this
    }

    companion object {
        private val cutAll = SwipeBinding(SwipeAction.CUT_ALL)
        private val copyAll = SwipeBinding(SwipeAction.COPY_ALL)

        const val MAX_LENGTH = 32
        fun validText(text: String): Boolean = text.length in 1..MAX_LENGTH && text.isNotBlank() &&
            text.none { it.isISOControl() || it == '\uffff' || it == '\ufffe' } &&
            text.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == text

        fun decode(s: String): SwipeBinding = when {
            s.startsWith("TEXT:") -> SwipeBinding(SwipeAction.TEXT, s.substringAfter(':'))
            // Older preferences and theme exports allowed binding these separately.
            s == "CUT_ALL" -> SwipeBinding(SwipeAction.CUT)
            s == "COPY_ALL" -> SwipeBinding(SwipeAction.COPY)
            else -> SwipeBinding(SwipeAction.valueOf(s))
        }
    }
}

/** A disabled accent keeps both picks so toggling it never resets the palette. */
data class SwipeAccent(val light: Int, val dark: Int, val enabled: Boolean = true) : Serializable {
    fun color(isDark: Boolean) = if (isDark) dark else light

    companion object {
        private const val ACTIVE_GREEN = 0xff30d158.toInt()
        private const val ACTIVE_BLUE = 0xff0a84ff.toInt()

        val defaults = mapOf(
            SwipeAction.SELECT_ALL to SwipeAccent(ACTIVE_BLUE, ACTIVE_BLUE),
            SwipeAction.CUT_ALL to SwipeAccent(ACTIVE_BLUE, ACTIVE_BLUE),
            SwipeAction.COPY_ALL to SwipeAccent(ACTIVE_BLUE, ACTIVE_BLUE),
            SwipeAction.CUT to SwipeAccent(ACTIVE_GREEN, ACTIVE_GREEN),
            SwipeAction.COPY to SwipeAccent(ACTIVE_GREEN, ACTIVE_GREEN),
            SwipeAction.PASTE to SwipeAccent(ACTIVE_GREEN, ACTIVE_GREEN),
            SwipeAction.UNDO to SwipeAccent(ACTIVE_BLUE, ACTIVE_BLUE),
            SwipeAction.REDO to SwipeAccent(ACTIVE_BLUE, ACTIVE_BLUE)
        )

        // Before the two scopes shared a key, both used green. Retain custom colors per theme.
        fun upgradeWholeField(action: SwipeAction, accent: SwipeAccent): SwipeAccent {
            if (!action.wholeField) return accent
            return accent.copy(
                light = if (accent.light == ACTIVE_GREEN) ACTIVE_BLUE else accent.light,
                dark = if (accent.dark == ACTIVE_GREEN) ACTIVE_BLUE else accent.dark
            )
        }
    }
}

data class SwipeShortcuts(
    val enabled: Boolean = false,
    val mode: SwipeHint = SwipeHint.AUTO,
    val bindings: Map<Char, SwipeBinding> = defaults,
    val highlight: Boolean = true,
    val accents: Map<SwipeAction, SwipeAccent> = SwipeAccent.defaults,
    val layouts: Map<SwipeLayout, Map<Char, SwipeBinding>> = defaultLayouts,
    val smartCutCopy: Boolean = true
) : Serializable {
    init {
        require(bindings.keys.all { it in 'A'..'Z' })
        require(accents.keys == SwipeAccent.defaults.keys)
        require(layouts.keys == defaultLayouts.keys)
        require(layouts.all { (layout, keys) -> keys.keys.all { it in layout.keys } })
    }

    fun accent(action: SwipeAction, dark: Boolean): Int? =
        if (highlight) accents[action]?.takeIf { it.enabled }?.color(dark) else null

    fun bindingsFor(layout: SwipeLayout) = if (layout == SwipeLayout.LETTERS) bindings else layouts.getValue(layout)

    // Resolve for display and dispatch without rewriting the user's saved binding.
    fun resolve(binding: SwipeBinding, selected: Boolean): SwipeBinding =
        if (smartCutCopy && !selected) binding.forWholeField() else binding

    fun assign(key: Char, binding: SwipeBinding?, layout: SwipeLayout = SwipeLayout.LETTERS): SwipeShortcuts {
        val old = bindingsFor(layout)
        val updated = if (binding == null) old - key else old + (key to binding)
        return if (layout == SwipeLayout.LETTERS) copy(bindings = updated)
        else copy(layouts = layouts + (layout to updated))
    }

    companion object {
        val defaults = mapOf(
            'A' to SwipeAction.SELECT_ALL, 'X' to SwipeAction.CUT, 'C' to SwipeAction.COPY,
            'V' to SwipeAction.PASTE, 'Z' to SwipeAction.UNDO, 'Y' to SwipeAction.REDO,
            'B' to SwipeAction.CLIPBOARD, 'E' to SwipeAction.EMOJI
        ).mapValues { SwipeBinding(it.value) }

        private val gridDefaults = mapOf(
            '1' to SwipeAction.SELECT_ALL, '2' to SwipeAction.CLIPBOARD, '3' to SwipeAction.EMOJI,
            '4' to SwipeAction.CUT, '5' to SwipeAction.COPY, '6' to SwipeAction.PASTE,
            '7' to SwipeAction.UNDO, '9' to SwipeAction.REDO
        ).mapValues { SwipeBinding(it.value) }
        val defaultLayouts = SwipeLayout.additional.associateWith { if (it.grid) gridDefaults else defaults }

        fun decodeKeys(source: Map<*, *>) = source.entries.associate { (key, value) ->
            (key as String).single() to SwipeBinding.decode(value as String)
        }

        fun decode(enabled: Boolean, mode: String, source: Map<*, *>) =
            SwipeShortcuts(enabled, SwipeHint.valueOf(mode), decodeKeys(source))
    }
}
