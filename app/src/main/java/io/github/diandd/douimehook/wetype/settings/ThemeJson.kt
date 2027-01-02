package io.github.diandd.douimehook.wetype.settings

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.core.graphics.PathParser
import io.github.diandd.douimehook.wetype.graphics.SvgPathImporter
import io.github.diandd.douimehook.wetype.graphics.SvgPathNormalizer
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Profiles
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Snapshot
import java.io.StringReader
import java.io.StringWriter

/** Only export appearance and keyboard options. Device state and editor contents stay local. */
internal object ThemeJson {
    private const val FORMAT = "douime-theme"
    private const val VERSION = 10
    private const val SMART_CUT_COPY = "swipeDownSmartCutCopy"
    // Leave room for ClipData metadata and UTF-16 expansion in the clipboard transaction.
    const val MAX_CHARS = 256 * 1024
    class UnsupportedVersion : IllegalArgumentException()
    class TooLarge : IllegalArgumentException()

    fun encode(profiles: Profiles): String {
        validate(profiles)
        val out = StringWriter()
        JsonWriter(out).use { json ->
            json.beginObject()
            json.name("format").value(FORMAT)
            json.name("schemaVersion").value(VERSION.toLong())
            json.name("light").profile(profiles.light)
            json.name("dark").profile(profiles.dark)
            json.name("keyboard").beginObject()
            json.name("appleKeySounds").value(profiles.appleKeySounds)
            json.name("numberPadFirst").value(profiles.numberPadFirst)
            json.name("numberBackLeft").value(profiles.numberBackLeft)
            json.name("emojiKey").value(profiles.emojiKey)
            json.name("undoDeletes").value(profiles.undoDeletes)
            json.name("swipeDelete").value(profiles.swipeDelete)
            json.name("returnAfterPaste").value(profiles.returnAfterPaste)
            json.name("swipeDownEnabled").value(profiles.shortcuts.enabled)
            json.name(SMART_CUT_COPY).value(profiles.shortcuts.smartCutCopy)
            json.name("swipeDownMode").value(profiles.shortcuts.mode.name)
            json.name("swipeDownHighlight").value(profiles.shortcuts.highlight)
            json.name("swipeDownAccents").beginObject()
            profiles.shortcuts.accents.forEach { (action, accent) ->
                json.name(action.name).beginObject()
                json.name("enabled").value(accent.enabled)
                json.name("light").value(color(accent.light))
                json.name("dark").value(color(accent.dark))
                json.endObject()
            }
            json.endObject()
            json.name("wideNine").value(profiles.wideNine.name)
            json.name("keyFont").value(profiles.keyFont.exportValue())
            json.name("candidateFollowsKeyFont").value(profiles.candidateFollowsKeyFont)
            json.name("swipeDownLayouts").beginObject()
            profiles.shortcuts.layouts.forEach { (layout, bindings) ->
                json.name(layout.name).beginObject()
                bindings.toSortedMap().forEach { (key, action) -> json.name(key.toString()).value(action.encode()) }
                json.endObject()
            }
            json.endObject()
            json.name("swipeDownKeys").beginObject()
            profiles.shortcuts.bindings.toSortedMap().forEach { (key, action) ->
                json.name(key.toString()).value(action.encode())
            }
            json.endObject()
            json.endObject()
            json.endObject()
        }
        if (out.buffer.length > MAX_CHARS) throw TooLarge()
        return out.toString()
    }

    private fun color(value: Int) = "#" + value.toUInt().toString(16).padStart(8, '0').uppercase()

    private fun JsonWriter.profile(s: Snapshot) {
        beginObject()
        name("backgroundColor").value(color(s.backgroundColor))
        name("blurRadius").value(s.blurRadius.toLong())
        name("cornerRadius").value(s.cornerRadius.toLong())
        name("keyCornerRadius").value(s.keyCornerRadius.toLong())
        name("edgeHighlightEnabled").value(s.edgeHighlightEnabled)
        name("edgeHighlightIntensity").value(s.edgeHighlightIntensity.toLong())
        name("candidateBackgroundAlpha").value(s.candidateBackgroundAlpha.toLong())
        name("candidateBackgroundCorner").value(s.candidateBackgroundCorner as Number)
        name("candidateBackgroundLeftMarginDp").value(s.candidateBackgroundLeftMarginDp.toLong())
        name("candidatePinyinLeftMarginDp").value(s.candidatePinyinLeftMarginDp.toLong())
        name("appearanceColors").beginObject()
        for ((id, value) in s.appearanceColors.toSortedMap()) name(id).value(color(value))
        endObject()
        name("followingColors").beginArray()
        s.followingColors.sorted().forEach { value(it) }
        endArray()
        name("toolbarIconBgOpacity").value(s.toolbarIconBgOpacity.toLong())
        name("customIconPath").value(s.customIconPath)
        name("iconScale").value(s.iconScale as Number)
        name("hyperMaterialEnabled").value(s.hyperMaterialEnabled)
        name("glassOverrides").beginObject()
        val g = s.glassOverrides
        fun array(key: String, values: List<Number>?) {
            if (values == null) return
            name(key).beginArray()
            for (number in values) value(number)
            endArray()
        }
        array("glass", g.glass)
        array("blurRadii", g.blurRadii)
        array("bloom", g.bloom)
        g.materialType?.let { name("materialType").value(it.toLong()) }
        endObject()
        endObject()
    }

    fun decode(source: String, current: Profiles): Profiles {
        if (source.length > MAX_CHARS) throw TooLarge()
        val top = JsonReader(StringReader(source)).use {
            val root = it.readObject(0)
            require(it.peek() == JsonToken.END_DOCUMENT)
            root
        }
        require(top["format"] == FORMAT)
        val fields = setOf("format", "schemaVersion", "light", "dark")
        val keyboard = when (val version = top["schemaVersion"] as? Int ?: throw UnsupportedVersion()) {
            1 -> {
                // Version 1 contained only appearance. Preserve the current switches.
                require(top.keys == fields)
                current
            }
            in 2..VERSION -> {
                require(top.keys == fields + "keyboard")
                val settings = top["keyboard"] as Map<*, *>
                val keys = setOf("appleKeySounds", "numberPadFirst", "numberBackLeft", "emojiKey", "undoDeletes")
                val editKeys = keys + "swipeDelete"
                val swipeKeys = editKeys + setOf("swipeDownEnabled", "swipeDownMode", "swipeDownKeys")
                val accentKeys = swipeKeys + setOf("swipeDownHighlight", "swipeDownAccents")
                val layoutKeys = accentKeys + setOf("swipeDownLayouts", "wideNine")
                val fontKeys = layoutKeys + setOf("keyFont", "candidateFollowsKeyFont")
                val pasteKeys = fontKeys + "returnAfterPaste"
                require(settings.keys == when (version) {
                    2 -> keys
                    3 -> editKeys
                    4 -> swipeKeys
                    5 -> accentKeys
                    6 -> layoutKeys
                    7 -> layoutKeys + "keyFont"
                    8 -> fontKeys
                    9 -> pasteKeys
                    // Earlier exports of 1.31.0.3 do not include this switch.
                    else -> if (SMART_CUT_COPY in settings) pasteKeys + SMART_CUT_COPY else pasteKeys
                })
                current.copy(
                    appleKeySounds = settings["appleKeySounds"] as Boolean,
                    numberPadFirst = settings["numberPadFirst"] as Boolean,
                    numberBackLeft = settings["numberBackLeft"] as Boolean,
                    emojiKey = settings["emojiKey"] as Boolean,
                    undoDeletes = settings["undoDeletes"] as Boolean,
                    swipeDelete = if (version == 2) current.swipeDelete else settings["swipeDelete"] as Boolean,
                    returnAfterPaste = if (version < 9) current.returnAfterPaste else settings["returnAfterPaste"] as Boolean,
                    wideNine = if (version < 6) current.wideNine else WideNineMode.valueOf(settings["wideNine"] as String),
                    keyFont = if (version < 7) current.keyFont else current.keyFont.importValue(settings["keyFont"] as String),
                    candidateFollowsKeyFont = if (version < 8) current.candidateFollowsKeyFont
                        else settings["candidateFollowsKeyFont"] as Boolean,
                    shortcuts = if (version < 4) current.shortcuts else SwipeShortcuts.decode(
                        settings["swipeDownEnabled"] as Boolean, settings["swipeDownMode"] as String,
                        settings["swipeDownKeys"] as Map<*, *>
                    ).copy(
                        smartCutCopy = if (SMART_CUT_COPY in settings) settings[SMART_CUT_COPY] as Boolean
                            else current.shortcuts.smartCutCopy,
                        layouts = if (version < 6) current.shortcuts.layouts else {
                            val layouts = settings["swipeDownLayouts"] as Map<*, *>
                            require(layouts.keys == SwipeLayout.additional.map { it.name }.toSet())
                            SwipeLayout.additional.associateWith { SwipeShortcuts.decodeKeys(layouts[it.name] as Map<*, *>) }
                        },
                        highlight = if (version < 5) current.shortcuts.highlight else settings["swipeDownHighlight"] as Boolean,
                        accents = if (version < 5) current.shortcuts.accents else accents(settings, version)
                    )
                )
            }
            else -> throw UnsupportedVersion()
        }
        val loaded = keyboard.copy(light = profile(top["light"]), dark = profile(top["dark"]))
        // Validate both original profiles before resolving conflicting legacy layout values.
        validate(loaded)
        return loaded.withSharedAppearance()
    }

    private fun accents(settings: Map<*, *>, version: Int): Map<SwipeAction, SwipeAccent> {
        val colors = settings["swipeDownAccents"] as Map<*, *>
        val expected = SwipeAccent.defaults.keys.filter { version >= 10 || !it.wholeField }
        require(colors.keys == expected.map { it.name }.toSet())
        return SwipeAccent.defaults.mapValues { (action, default) ->
            if (action !in expected) return@mapValues default
            val entry = colors[action.name] as Map<*, *>
            require(entry.keys == setOf("enabled", "light", "dark"))
            val accent = SwipeAccent(parseColor(entry["light"]), parseColor(entry["dark"]), entry["enabled"] as Boolean)
            if (SMART_CUT_COPY in settings) accent else SwipeAccent.upgradeWholeField(action, accent)
        }
    }

    // At most keyboard -> swipeDownAccents or swipeDownLayouts -> action or layout.
    private fun JsonReader.readObject(depth: Int): Map<String, Any> {
        require(depth <= 3)
        val entries = mutableMapOf<String, Any>()
        beginObject()
        while (hasNext()) {
            val key = nextName()
            require(key !in entries && entries.size < 26)
            entries[key] = when (peek()) {
                JsonToken.BEGIN_OBJECT -> readObject(depth + 1)
                JsonToken.BEGIN_ARRAY -> {
                    val items = mutableListOf<Any>()
                    beginArray()
                    while (hasNext()) {
                        require(items.size < 42)
                        items.add(scalar())
                    }
                    endArray()
                    items
                }
                else -> scalar()
            }
        }
        endObject()
        return entries
    }

    private fun JsonReader.scalar(): Any = when (peek()) {
        JsonToken.STRING -> nextString()
        JsonToken.BOOLEAN -> nextBoolean()
        JsonToken.NUMBER -> {
            val raw = nextString()
            raw.toIntOrNull() ?: raw.toFloat().also { require(it.isFinite()) }
        }
        else -> throw IllegalArgumentException()
    }

    private val argb = Regex("#[0-9a-fA-F]{8}")
    private fun parseColor(value: Any?): Int {
        require(value is String && argb.matches(value))
        return value.substring(1).toLong(16).toInt()
    }

    private fun profile(value: Any?): Snapshot {
        val obj = value as Map<*, *>
        require(obj.size == 17)
        val colors = (obj["appearanceColors"] as Map<*, *>).entries.associate {
            (it.key as String) to parseColor(it.value)
        }
        val following = (obj["followingColors"] as List<*>).map { it as String }
        require(following.distinct().size == following.size)
        val g = obj["glassOverrides"] as Map<*, *>
        require(g.keys.all { it in setOf("glass", "blurRadii", "bloom", "materialType") })
        fun floats(key: String) = (g[key] as List<*>?)?.map { (it as Number).toFloat() }
        return Snapshot(
            backgroundColor = parseColor(obj["backgroundColor"]),
            blurRadius = obj["blurRadius"] as Int,
            cornerRadius = obj["cornerRadius"] as Int,
            keyCornerRadius = obj["keyCornerRadius"] as Int,
            edgeHighlightEnabled = obj["edgeHighlightEnabled"] as Boolean,
            edgeHighlightIntensity = obj["edgeHighlightIntensity"] as Int,
            candidateBackgroundAlpha = obj["candidateBackgroundAlpha"] as Int,
            candidateBackgroundCorner = (obj["candidateBackgroundCorner"] as Number).toFloat(),
            candidateBackgroundLeftMarginDp = obj["candidateBackgroundLeftMarginDp"] as Int,
            candidatePinyinLeftMarginDp = obj["candidatePinyinLeftMarginDp"] as Int,
            appearanceColors = colors,
            toolbarIconBgOpacity = obj["toolbarIconBgOpacity"] as Int,
            customIconPath = obj["customIconPath"] as String,
            iconScale = (obj["iconScale"] as Number).toFloat(),
            hyperMaterialEnabled = obj["hyperMaterialEnabled"] as Boolean,
            glassOverrides = GlassMaterialOverrides(floats("glass"),
                (g["blurRadii"] as List<*>?)?.map { it as Int }, floats("bloom"), g["materialType"] as Int?),
            followingColors = following.toSet()
        )
    }

    private fun validate(profiles: Profiles) {
        // Reject invalid ranges, unknown colors and cycles instead of silently clipping a theme.
        require(WeTypeSettings.run { profiles.normalized() } == profiles)
        validateIcon(profiles.light.customIconPath)
        validateIcon(profiles.dark.customIconPath)
    }

    fun validateIcon(source: String) {
        if (source.isBlank()) return
        if (source.length > MAX_CHARS) throw TooLarge()
        val paths = if (source.trimStart().startsWith('<')) {
            require(!source.contains("<!DOCTYPE", ignoreCase = true))
            SvgPathImporter.extractPaths(source).map { it.pathData }
        } else source.lines().map { it.trim() }.filter { it.isNotEmpty() }
        require(paths.isNotEmpty())
        for (data in paths) {
            require(data.trimStart().firstOrNull()?.lowercaseChar() == 'm')
            requireNotNull(PathParser.createPathFromPathData(SvgPathNormalizer.normalize(data)))
        }
    }
}
