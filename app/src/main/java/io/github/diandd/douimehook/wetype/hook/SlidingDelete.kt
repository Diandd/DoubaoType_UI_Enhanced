package io.github.diandd.douimehook.wetype.hook

import java.text.BreakIterator
import java.util.Locale

/** Only the text to the left of the cursor at DOWN can be restored by this stroke.
 * Boundaries are UTF-16 offsets for InputConnection, one per visible character. */
internal class SlidingDelete(
    private val start: DeleteSample,
    private var originX: Float,
    private val stride: Float
) {
    private val cuts = IntArray(start.left.length + 1)
    private var limit = 0
    var deleted = 0
        private set

    init {
        val chars = BreakIterator.getCharacterInstance(Locale.ROOT)
        chars.setText(start.left)
        cuts[0] = chars.last()
        while (true) {
            val cut = chars.previous()
            // A limited window may start in the middle of an emoji or accent.
            if (cut == BreakIterator.DONE || cut == 0 && start.cursor != start.left.length) break
            cuts[++limit] = cut
        }
    }

    fun target(x: Float): Int {
        // Clamp both ends of the stroke. Overtravel must not delay a reversal
        // after deleting everything or restoring the last character.
        originX = originX.coerceIn(x, x + limit * stride)
        val distance = ((originX - x) / stride).coerceIn(0f, limit.toFloat())
        // Leave a small dead band at each boundary to avoid delete/insert jitter.
        return when {
            distance >= deleted + 1 -> distance.toInt()
            distance < deleted - .35f -> (distance + .35f).toInt()
            else -> deleted
        }
    }

    fun matches(live: DeleteSample): Boolean {
        val end = cuts[deleted]
        return live.cursor == start.cursor - (start.left.length - end) &&
            live.right == start.right && live.left.regionMatches(live.left.length - end, start.left, 0, end)
    }

    // A fast MOVE may cross multiple boundaries. Issue a separate edit for
    // each character in travel order after the caller checks the editor.
    fun moveTo(next: Int, erase: (Int) -> Boolean, restore: (String) -> Boolean): Boolean {
        if (next !in 0..limit) return false
        val step = if (next > deleted) 1 else -1
        while (deleted != next) {
            val from = cuts[deleted]
            val to = cuts[deleted + step]
            val ok = if (to < from) erase(from - to) else restore(start.left.substring(from, to))
            if (!ok) return false
            deleted += step
        }
        return true
    }
}
