package io.github.diandd.douimehook.wetype.hook

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Native floating layouts compress the row pitch and column pitch independently.
 * Use the same end inset for a key, its double-height action and the symbol rail.
 * Derive it from the whole four-row board, never from the width of the space bar.
 * Only trim tall faces. The IME keeps the full native touch rectangles.
 */
internal fun doubaoFloatingInset(width: Int, height: Int, faceHeight: Int, reduction: Int = 0): Int {
    if (width <= 0 || height <= 0 || faceHeight <= 0) return 0
    // The host has already reduced the row pitch. Credit that reduction
    // against the old visual trim to keep the cap at its previous height.
    if (reduction > 0) {
        val originalFace = faceHeight + (reduction * .204f).roundToInt()
        val previous = doubaoFloatingInset(width, height + reduction, originalFace)
        return (previous - reduction * .102f).roundToInt().coerceAtLeast(0)
    }
    val row = height / 4f
    val standard = minOf(faceHeight.toFloat(), row * .816f)
    val target = width * .108f
    val limit = minOf(row * .06f, faceHeight * .075f)
    return ((standard - target) * .5f).coerceIn(0f, limit).roundToInt()
}

/**
 * The light and dark skins exchange the normal and function-key fills on press.
 * In the transparent skin both kinds use the same color. Retain only visible
 * key geometry and transient highlights, independent of labels and key codes.
 */
internal class DoubaoKeyFaces {
    class Face(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val cx = (left + right) * .5f
        val cy = (top + bottom) * .5f
        val width = right - left
        val height = bottom - top
        // A host may use a full-height letter slot even when a hint is present.
        // The hint belongs only to the current drawing of this particular cap.
        var caption = KeyCaption.OTHER
        var dimArrow = false
        var hasSwipeHint = false
        var swipeLabel: String? = null
        var labelBottom = 0f
        var insetY = 0
        val visualTop get() = top + insetY
        val visualBottom get() = bottom - insetY
        val visualHeight get() = height - insetY * 2
        var radius = 0f
        var lightInk = false
        var visible = true
        var releaseTime: Long? = null

        fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
    }

    private val keys = ArrayList<Face>(48)
    val visibleFaces: List<Face> get() = keys
    // Wait for a complete keyboard, not a popup or a partially redrawn action key.
    fun singleRowHeight(): Int? {
        val caps = keys.filter { it.visible && it.swipeLabel != null && it.visualHeight > 0 }
        if (caps.size < 8) return null
        return caps.map { it.visualHeight }.sorted()[caps.size / 2]
    }
    private val held = HashMap<Int, Face>()
    private var rebuilding = false
    private var fading = false

    fun beginLayout() {
        rebuilding = true
        for (key in keys) key.visible = false
    }

    fun record(left: Int, top: Int, right: Int, bottom: Int, radius: Float, color: Int,
               dark: Boolean, insetY: Int = 0) {
        if (left >= right || top >= bottom) return
        var face: Face? = null
        for (i in keys.indices.reversed()) {
            val key = keys[i]
            if (left == key.left && right == key.right && top == key.top && bottom == key.bottom) {
                face = key
                break
            }
            // Partial keyboard redraws can replace one wide key with several narrow ones.
            if (key.cx >= left && key.cx < right && key.cy >= top && key.cy < bottom ||
                key.contains((left + right) * .5f, (top + bottom) * .5f)) {
                held.values.removeAll { it === key }
                keys.removeAt(i)
            }
        }
        val key = face ?: Face(left, top, right, bottom).also { keys.add(it) }
        key.hasSwipeHint = false
        key.swipeLabel = null
        key.labelBottom = 0f
        key.caption = KeyCaption.OTHER
        key.dimArrow = false
        key.insetY = insetY
        key.radius = radius
        key.visible = true
        val luma = (color shr 16 and 255) * 299 + (color shr 8 and 255) * 587 + (color and 255) * 114
        key.lightInk = if (color ushr 24 < 128) dark else luma < 145000
    }

    fun finishLayout() {
        if (rebuilding) {
            held.values.removeAll { !it.visible }
            keys.removeAll { !it.visible }
            rebuilding = false
        }
    }

    fun at(x: Float, y: Float): Face? = keys.lastOrNull { it.visible && it.contains(x, y) }

    fun hit(x: Float, y: Float): Face? {
        at(x, y)?.let { return it }
        var best: Face? = null
        var distance = Float.MAX_VALUE
        for (key in keys) {
            if (!key.visible) continue
            val dx = (abs(x - key.cx) - key.width / 2f).coerceAtLeast(0f)
            val dy = (abs(y - key.cy) - key.height / 2f).coerceAtLeast(0f)
            val d = dx * dx + dy * dy
            val slop = minOf(key.width, key.height) * .18f
            if (d <= slop * slop && d < distance) {
                distance = d
                best = key
            }
        }
        return best
    }

    fun press(pointer: Int, x: Float, y: Float): Boolean {
        if (pointer in held) return false
        val target = hit(x, y) ?: return false
        target.releaseTime = null
        held[pointer] = target
        return true
    }

    fun up(pointer: Int, now: Long): Boolean {
        val key = held.remove(pointer) ?: return false
        if (!held.containsValue(key)) {
            key.releaseTime = now
            fading = true
        }
        return true
    }

    fun cancel(): Boolean {
        val active = held.isNotEmpty() || fading
        held.clear()
        if (fading) for (key in keys) key.releaseTime = null
        fading = false
        return active
    }

    // Painted after the host blits its cached bitmap. Nothing is baked into
    // that cache, even for an up event arriving before the first display frame.
    fun draw(now: Long, render: (Face, Int) -> Unit): Boolean {
        if (held.isEmpty() && !fading) return false
        fading = false
        for (key in keys) {
            val start = key.releaseTime
            val fraction = when {
                held.containsValue(key) -> 1f
                start == null -> continue
                now - start >= 106L -> {
                    key.releaseTime = null
                    continue
                }
                else -> {
                    fading = true
                    ((106L - (now - start)) / 80f).coerceIn(0f, 1f)
                }
            }
            val alpha = ((if (key.lightInk) 78 else 63) * fraction).toInt()
            render(key, (alpha shl 24) or if (key.lightInk) 0x00ffffff else 0)
        }
        return fading
    }
}

internal fun isDoubaoPunctuation(text: String): Boolean = text == "，" || text == "。" ||
    text == "、" || text == "," || text == "." || text == "．"

internal fun doubaoPunctuationOffset(inkCenter: Float, advance: Float, labelCenter: Float, keyCenter: Float): Float =
    keyCenter - labelCenter + advance * .5f - inkCenter
