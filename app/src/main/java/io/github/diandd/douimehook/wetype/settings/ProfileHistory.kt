package io.github.diandd.douimehook.wetype.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Profiles

/** Local to one settings window. Keep both palettes and keyboard options together. */
internal class ProfileHistory(initial: Profiles) {
    private val previous = ArrayDeque<Profiles>()
    private var current = initial
    private var lastGesture: Any? = null
    var canUndo by mutableStateOf(false)
        private set

    fun fontIds(): Set<String> = previous.mapTo(mutableSetOf(current.keyFont.fileId)) { it.keyFont.fileId }

    fun record(next: Profiles, gesture: Any? = null) {
        if (next == current) return
        if (gesture == null || gesture !== lastGesture) {
            if (previous.size == 24) previous.removeFirst()
            previous.addLast(current)
            lastGesture = gesture
        } else if (next == previous.last()) {
            // Returning the thumb to its starting position cancels the entire edit.
            previous.removeLast()
            lastGesture = null
        }
        current = next
        canUndo = previous.isNotEmpty()
    }

    fun undo(): Profiles? {
        current = previous.removeLastOrNull() ?: return null
        lastGesture = null
        canUndo = previous.isNotEmpty()
        return current
    }
}
