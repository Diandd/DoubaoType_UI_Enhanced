package io.github.diandd.douimehook.wetype.hook

import android.graphics.Typeface
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.getObjectAs
import io.github.diandd.douimehook.xposed.hookAfter
import io.github.diandd.douimehook.xposed.loadClassOrNull
import io.github.diandd.douimehook.xposed.sameAs
import java.util.WeakHashMap

/** Limit replacements to the words and syllables. Leave the toolbar, badges,
 * action icons and the editor's own composing spans alone. */
internal object DoubaoCandidateFonts {
    private const val MORE = "com.bytedance.common_biz.more_candidate."
    private data class Face(val original: Typeface?, val applied: Typeface?)
    private val labels = WeakHashMap<TextView, Face>()
    private val pinyinPadding = WeakHashMap<TextView, Boolean>()
    private val measures = WeakHashMap<TextPaint, Face>()

    private fun selected(): Typeface? {
        if (!WeTypeSettings.readProfilesXposed().candidateFollowsKeyFont) return null
        return WeTypeSettings.hostContext?.let(DoubaoKeyboard::textFace)
    }

    // Recycled rows may already have a new host-provided style on the next bind.
    private fun replacement(old: Face?, current: Typeface?, target: Typeface?): Face {
        val original = if (old != null && old.applied == current) old.original else current
        val next = target ?: original
        return if (old != null && old.original == original && old.applied == next) old else Face(original, next)
    }

    fun apply(label: TextView, face: Typeface? = selected()) {
        val next = replacement(labels[label], label.typeface, face)
        labels[label] = next
        if (label.typeface != next.applied) label.typeface = next.applied
    }

    fun applyPinyin(label: TextView, face: Typeface? = selected()) {
        apply(label, face)
        // The fixed-height preedit row centers a single line. Reserving space for
        // the font's tallest glyph (including SF symbols) can push its baseline
        // below the row. Use ascent/descent for both parts of the same syllable.
        val original = pinyinPadding.getOrPut(label) { label.includeFontPadding }
        val padded = face == null && original
        if (label.includeFontPadding != padded) label.includeFontPadding = padded
    }

    fun row(view: View, face: Typeface? = selected()) {
        if (view is TextView) apply(view, face)
        if (view is ViewGroup) for (i in 0 until view.childCount) row(view.getChildAt(i), face)
    }

    private fun measure(paint: TextPaint, face: Typeface?) {
        val next = replacement(measures[paint], paint.typeface, face)
        measures[paint] = next
        if (paint.typeface != next.applied) paint.typeface = next.applied
    }

    fun install() {
        for (name in listOf("MoreCandidateWordAdapter", "MoreCandidateSyllableAdapter")) {
            val methods = loadClassOrNull(MORE + name)?.declaredMethods ?: continue
            // Both the expanded list and the wide nine-key layout use these adapters.
            methods.firstOrNull {
                it.name == "onBindViewHolder" && it.parameterCount == 2 && it.parameterTypes[1] == Integer.TYPE
            }?.hookAfter { param ->
                val item = param[0]?.getObjectAs<View>("itemView") ?: return@hookAfter
                row(item, selected())
            }
            // Doubao measures words before it creates the corresponding TextViews.
            methods.firstOrNull {
                it.returnType == TextPaint::class.java &&
                    it.parameterTypes.sameAs(java.lang.Float.TYPE, java.lang.Boolean.TYPE)
            }?.hookAfter { param ->
                (param.result as? TextPaint)?.let { measure(it, selected()) }
            }
        }
    }

    fun refresh(face: Typeface? = selected()) {
        measures.keys.toList().forEach { measure(it, face) }
        labels.keys.toList().forEach {
            if (it in pinyinPadding) applyPinyin(it, face) else apply(it, face)
        }
    }

    fun release() {
        refresh(null)
        labels.clear()
        pinyinPadding.clear()
        measures.clear()
    }
}
