package io.github.diandd.douimehook.ui

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import io.github.diandd.douimehook.R
import io.github.diandd.douimehook.wetype.graphics.CandidateAppearance
import io.github.diandd.douimehook.wetype.graphics.SfSymbols
import io.github.diandd.douimehook.wetype.graphics.WeTypeColorOsMaterial
import io.github.diandd.douimehook.wetype.graphics.WeTypeCornerRadii
import io.github.diandd.douimehook.wetype.graphics.createWeTypeContinuousRoundedPath
import io.github.diandd.douimehook.wetype.hook.DOUBAO_HINT_HEIGHT
import io.github.diandd.douimehook.wetype.hook.DOUBAO_HINT_WIDTH
import io.github.diandd.douimehook.wetype.hook.DoubaoLabel
import io.github.diandd.douimehook.wetype.hook.WeTypeIconDrawable
import io.github.diandd.douimehook.wetype.hook.doubaoLineCenter
import io.github.diandd.douimehook.wetype.hook.doubaoRadius
import io.github.diandd.douimehook.wetype.settings.DOUBAO_BLUE
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings

internal data class PreviewStyle(
    val dark: Boolean,
    val keys: Int,
    val keyCorner: Int,
    val brand: Int,
    val candidate: Int,
    val candidateAlpha: Int,
    val candidateCorner: Int,
    val candidateMargin: Int,
    val pinyinMargin: Int,
    val icon: String,
    val iconColor: Int,
    val iconOpacity: Int,
    val iconScale: Float,
    val contour: Boolean
)

/** Fixed demo text. The sample has no input connection and never asks for typing data. */
@Composable
internal fun KeyboardSampleView(
    style: PreviewStyle,
    outerCorner: Dp,
    rows: Int,
    toolbar: Boolean,
    emojiKey: Boolean,
    onCandidates: () -> Unit,
    onKeys: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val assets = context.assets
    val paint = remember(assets) { KeyboardPainter(assets) }
    val bar = if (toolbar) {
        val speak = stringResource(R.string.settings_preview_speak)
        remember(context, style.dark, speak) { IdleToolbar(context.applicationContext, style.dark, speak, assets) }
    } else null
    val headerLabel = if (toolbar) stringResource(R.string.settings_preview_toolbar) else stringResource(
        R.string.settings_preview_candidates, KeyboardSample.FIRST_WORD, KeyboardSample.PINYIN
    )
    val keysLabel = stringResource(R.string.settings_preview_keys)
    val geometry = remember(style.keyCorner, toolbar, emojiKey) {
        KeyGeometry(style.keyCorner, KeyboardSample.forPreview(toolbar, emojiKey))
    }
    Column(
        modifier.fillMaxWidth().drawWithCache {
            val scale = size.width / KeyboardSample.WIDTH
            val edges = if (scale > 0f) paint.edges(outerCorner.toPx() / scale, rows) else BarEdges()
            onDrawBehind {
                drawIntoCanvas { canvas ->
                    val target = canvas.nativeCanvas
                    val save = target.save()
                    target.scale(scale, scale)
                    if (bar != null) bar.draw(target, style, edges.tools) else paint.candidates(target, style, edges)
                    paint.keyboard(target, style, rows, geometry)
                    target.restoreToCount(save)
                }
            }
        }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(KeyboardSample.WIDTH / KeyboardSample.BAR)
            .semantics { contentDescription = headerLabel }
            .clickable(enabled = !toolbar, onClick = onCandidates))
        Box(Modifier.fillMaxWidth().aspectRatio(KeyboardSample.WIDTH / (KeyboardSample.height(rows) - KeyboardSample.BAR))
            .semantics { contentDescription = keysLabel }
            .clickable(onClick = onKeys))
    }
}

/** Layout only. Draw the actual keys on the settings card, without another keyboard background. */
@Composable
internal fun NumberPadOrder(backLeft: Boolean, dark: Boolean) {
    val symbols = stringResource(R.string.settings_number_symbols)
    val description = stringResource(
        if (backLeft) R.string.settings_number_order_left else R.string.settings_number_order_default
    )
    val assets = LocalContext.current.assets
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 432.dp).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 16.dp)
                .aspectRatio(KeyboardSample.WIDTH / KeyboardSample.HEIGHT)
                .clearAndSetSemantics { contentDescription = description }
                .drawWithCache {
                    val row = KeyGeometry(WeTypeSettings.DEFAULT_KEY_CORNER_RADIUS, KeyboardSample.numberPadRow(backLeft, symbols))
                    val painter = KeyboardPainter(assets)
                    val scale = size.width / KeyboardSample.WIDTH
                    onDrawBehind {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.withScale(scale, scale) { painter.numberPad(this, row, dark) }
                        }
                    }
                }
        )
    }
}

private class KeyGeometry(corner: Int, val keys: List<KeyboardSample.Key>) {
    val contour = WeTypeColorOsMaterial.KeyContour()
    val paths = keys.map { it.width }.distinct().associateWith { width ->
        val radius = doubaoRadius(
            WeTypeSettings.keyCornerRadiusToHostUnits(corner), width, KeyboardSample.HEIGHT, KeyboardSample.LETTER
        )
        createWeTypeContinuousRoundedPath(width, KeyboardSample.HEIGHT, radius)
    }
}

// Read the actual continuous corner at the top of each line, in the same units as the glyphs.
private data class BarEdges(
    val composition: Float = 0f,
    val word: Float = 0f,
    val arrowShift: Float = 0f,
    val tools: KeyboardSample.ToolbarLayout = KeyboardSample.ToolbarLayout(12f)
)

private class KeyboardPainter(private val assets: AssetManager) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bounds = RectF()
    private val arrow = Path().apply { moveTo(331f, 37f); lineTo(338f, 44f); lineTo(345f, 37f) }
    private val ink = intArrayOf(0xff1d1e21.toInt(), 0xfff6f6fa.toInt())
    private fun foreground(style: PreviewStyle) = ink[if (style.dark) 1 else 0]

    private var lastCorner = -1f
    private var lastRows = 0
    private var cachedEdges = BarEdges()

    fun edges(corner: Float, rows: Int): BarEdges {
        if (corner == lastCorner && rows == lastRows) return cachedEdges
        val width = KeyboardSample.WIDTH
        val height = KeyboardSample.height(rows)
        val outline = createWeTypeContinuousRoundedPath(width, height, WeTypeCornerRadii(corner, corner, 0f, 0f))
        val mask = Region()
        mask.setPath(outline, Region(0, 0, width.toInt(), height.toInt()))
        fun inset(y: Int): Float {
            var left = 0
            while (left < width / 2 && !mask.contains(left, y)) left++
            return left + 2f
        }
        cachedEdges = BarEdges(
            composition = inset(5),
            word = inset(22),
            arrowShift = (inset(35) - 14f).coerceAtLeast(0f),
            tools = KeyboardSample.ToolbarLayout(inset(17))
        )
        lastCorner = corner
        lastRows = rows
        return cachedEdges
    }

    private fun label(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int) {
        text.textSize = size
        text.color = color
        c.drawText(value, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    fun candidates(c: Canvas, s: PreviewStyle, edges: BarEdges) {
        // The host has separate scrollers for the composing string and the selected word.
        text.textSize = 12f
        val pinyin = KeyboardSample.PINYIN
        val pinyinX = KeyboardSample.start(s.pinyinMargin, edges.composition) + text.measureText(pinyin) / 2f
        label(c, pinyin, pinyinX, 12f, 12f, s.candidate)
        val left = KeyboardSample.start(s.candidateMargin, edges.word)
        val radius = CandidateAppearance.radius(s.candidateCorner.toFloat(), 1f)
        fill.color = CandidateAppearance.fill(s.dark, s.candidateAlpha)
        c.drawRoundRect(left, 23f, left + KeyboardSample.FIRST_WIDTH, 56f, radius, radius, fill)
        label(c, KeyboardSample.FIRST_WORD, left + KeyboardSample.FIRST_WIDTH / 2f, 39.5f, KeyboardSample.WORD_SIZE, s.candidate)
        val divider = KeyboardSample.DIVIDER - edges.arrowShift
        KeyboardSample.wordCenters(left, divider).forEachIndexed { i, x ->
            label(c, KeyboardSample.alternatives[i], x, 39.5f, KeyboardSample.WORD_SIZE, foreground(s))
        }
        fill.color = if (s.dark) 0x52ffffff else 0x32000000
        fill.strokeWidth = 1f
        val saved = c.save()
        c.translate(-edges.arrowShift, 0f)
        c.drawLine(KeyboardSample.DIVIDER, 29f, KeyboardSample.DIVIDER, 50f, fill)
        fill.color = foreground(s)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 1.85f
        fill.strokeJoin = Paint.Join.ROUND
        c.drawPath(arrow, fill)
        c.restoreToCount(saved)
        fill.style = Paint.Style.FILL
    }

    fun numberPad(c: Canvas, row: KeyGeometry, dark: Boolean) {
        val normal = if (dark) 0xff454547.toInt() else 0xffebeef2.toInt()
        val color = ink[if (dark) 1 else 0]
        val disabled = if (dark) 0x55ffffff else 0x55000000
        val height = KeyboardSample.HEIGHT
        for (key in row.keys) c.withTranslation(key.x, key.y) {
            val back = key.title == "arrow.left"
            fill.color = if (back) DOUBAO_BLUE else normal
            drawPath(row.paths.getValue(key.width), fill)
            bounds.set(0f, 0f, key.width, height)
            when (key.title) {
                "arrow.left", "arrow.up" -> SfSymbols.drawSymbol(this, assets, key.title, bounds,
                    height * .4f, if (back) Color.WHITE else disabled, fitFraction = .78f)
                "0" -> SfSymbols.drawText(this, assets, key.title, bounds, height * .46f, color)
                "." -> SfSymbols.drawText(this, assets, key.title, bounds.centerX(), height * .61f, height * .36f, color)
                else -> SfSymbols.drawText(this, assets, key.title, bounds, height * .355f, color)
            }
        }
    }

    fun keyboard(c: Canvas, s: PreviewStyle, rows: Int, geometry: KeyGeometry) {
        val secondary = if (s.dark) 0xaaffffff.toInt() else 0x99000000.toInt()
        val ink = foreground(s)
        val keyColor = if (s.contour) WeTypeColorOsMaterial.keyFill(s.dark, s.keys) else s.keys
        for (k in geometry.keys) {
            if (k.y >= KeyboardSample.BAR + KeyboardSample.STEP * rows) break
            val width = k.width
            val height = KeyboardSample.HEIGHT
            val x = width / 2
            val y = height / 2
            val saved = c.save()
            c.translate(k.x, k.y)
            val path = geometry.paths.getValue(width)
            fill.color = if (k.title == "搜索") s.brand else keyColor
            c.drawPath(path, fill)
            if (s.contour && fill.alpha != 0) geometry.contour.draw(c, path, 0f, 0f, width, height, s.dark)
            bounds.set(0f, 0f, width, height)
            when (k.title) {
                "" -> Unit
                "face.smiling" -> SfSymbols.drawSymbol(c, assets, k.title, bounds, height * .4f, ink, fitFraction = .78f)
                "delete.left", "shift" -> SfSymbols.drawSymbol(c, assets, k.title, bounds, 15f, ink)
                "mic", "arrow.up" -> SfSymbols.drawSymbol(c, assets, k.title, bounds, 14f, secondary)
                "搜索" -> label(c, k.title, x, y, 13f, Color.WHITE)
                "分词" -> label(c, k.title, x, y, 11.5f, ink)
                "中英" -> {
                    label(c, "中", x - 4f, y - 5f, 11f, ink)
                    label(c, "英", x + 5f, y + 5f, 10f, secondary)
                }
                "123", "#+=" -> SfSymbols.drawText(c, assets, k.title, bounds,
                    if (k.title == "123" && width >= height * 1.12f) 15f else 13f, ink)
                else -> {
                    val pair = k.title == "，"
                    val upper = if (pair) DoubaoLabel.PAIRED_MARK else DoubaoLabel.HINT
                    val lower = if (pair) DoubaoLabel.PAIRED_MARK else DoubaoLabel.LETTER
                    val hintY = y + doubaoLineCenter(upper, k.hint, height, width, -y, KeyboardSample.WIDTH)
                    val mainY = y + doubaoLineCenter(lower, k.title, height, width,
                        if (pair) y else 0f, KeyboardSample.WIDTH, hasSwipeHint = !pair && k.hint.isNotEmpty())
                    if (pair) {
                        SfSymbols.drawText(c, assets, k.hint, x, hintY, 12f, secondary)
                    } else {
                        val halfW = width * DOUBAO_HINT_WIDTH / 2
                        val halfH = height * DOUBAO_HINT_HEIGHT / 2
                        bounds.set(x - halfW, hintY - halfH, x + halfW, hintY + halfH)
                        SfSymbols.drawText(c, assets, k.hint, bounds, 8f, secondary)
                    }
                    SfSymbols.drawText(c, assets, k.title, x, mainY, 16f, ink)
                }
            }
            c.restoreToCount(saved)
        }
    }
}

/** Use the host's own themed idle icons. Never change a drawable attached to the live keyboard. */
private class IdleToolbar(
    host: Context,
    dark: Boolean,
    private val speech: String,
    private val assets: AssetManager
) {
    private val resources = runCatching {
        val configuration = Configuration(host.resources.configuration)
        val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        host.createConfigurationContext(configuration).resources
    }.getOrNull()

    private fun icon(name: String): Drawable? = runCatching {
        val res = resources ?: return null
        val id = res.getIdentifier(name, "drawable", "com.bytedance.android.doubaoime")
        if (id == 0) null else res.getDrawable(id, null).mutate().apply { setBounds(-10, -10, 10, 10) }
    }.getOrNull()

    private val tools = icon("icon_toolbar_tools_box")
    private val voice = icon("icon_toolbar_big_speech_bar")
    private val emoji = icon("icon_toolbar_emoji")
    private val organize = icon("icon_toolbar_text_organize")
    private val hide = icon("icon_toolbar_close")
    private val custom = WeTypeIconDrawable().apply { setBounds(-15, -15, 15, 15) }
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) 0x1fffffff else 0xccffffff.toInt()
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) Color.WHITE else 0xff7f7f7f.toInt()
        textSize = 15f
        val maxWidth = KeyboardSample.SPEECH - 40f
        if (measureText(speech) > maxWidth) textSize *= maxWidth / measureText(speech)
    }
    private val speechWidth = ink.measureText(speech)
    private val line = Paint(ink).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val down = Path().apply { moveTo(-5.5f, -2f); lineTo(0f, 3.5f); lineTo(5.5f, -2f) }
    private val feather = Path().apply {
        moveTo(-4f, 7f)
        quadTo(-3f, -5f, 8f, -7f)
        lineTo(4.5f, -2.5f)
        lineTo(6.5f, -2f)
        quadTo(3f, 3f, -3f, 3f)
    }

    private inline fun button(c: Canvas, x: Float, width: Float = KeyboardSample.BUTTON, draw: () -> Unit) {
        val saved = c.save()
        c.translate(x, KeyboardSample.BAR / 2)
        val r = KeyboardSample.BUTTON / 2
        c.drawRoundRect(-width / 2, -r, width / 2, r, r, r, surface)
        draw()
        c.restoreToCount(saved)
    }

    fun draw(c: Canvas, style: PreviewStyle, layout: KeyboardSample.ToolbarLayout) {
        if (custom.hasCustomIcon(style.icon)) {
            val saved = c.save()
            c.translate(layout.logo, KeyboardSample.BAR / 2)
            custom.drawIcon(c, style.icon, style.iconScale, style.iconOpacity, style.iconColor,
                style.dark, style.dark.takeIf { style.contour })
            c.restoreToCount(saved)
        } else button(c, layout.logo) {
            if (tools != null) tools.draw(c) else {
                c.drawCircle(-3.8f, -3.8f, 3.1f, ink)
                c.drawCircle(-3.8f, 3.8f, 3.1f, ink)
                c.drawCircle(3.8f, 3.8f, 3.1f, ink)
                c.drawCircle(3.8f, -3.8f, 3.1f, ink)
            }
        }
        button(c, layout.speech, KeyboardSample.SPEECH) {
            val x = -(speechWidth + 2f) / 2
            c.drawText(speech, x + 12f, -(ink.ascent() + ink.descent()) / 2, ink)
            c.translate(x, 0f)
            voice?.draw(c) ?: SfSymbols.drawSymbol(c, assets, "mic", 0f, 0f, 17f, ink.color)
        }
        button(c, layout.emoji) {
            emoji?.draw(c) ?: SfSymbols.drawSymbol(c, assets, "face.smiling", 0f, 0f, 17f, ink.color)
        }
        button(c, layout.organize) {
            if (organize != null) organize.draw(c) else {
                c.drawPath(feather, line)
                c.drawLine(-6f, -6f, -6f, -2.5f, line)
                c.drawLine(-8f, -4.25f, -4f, -4.25f, line)
            }
        }
        button(c, layout.hide) { hide?.draw(c) ?: c.drawPath(down, line) }
    }
}
