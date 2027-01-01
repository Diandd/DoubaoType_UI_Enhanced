package io.github.diandd.douimehook.wetype.settings

import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Profiles

/** The editor stages immutable snapshots on the UI thread. Only disk writes are serialized. */
internal class ProfileAutoSave(initial: Profiles, private val write: (Profiles) -> Boolean) {
    @Volatile var pending = initial
    private var saved = initial

    // Read the latest snapshot *after* taking the lock. A queued slider write must
    // never overwrite a subsequent import or the final value flushed on dismissal.
    @Synchronized
    fun flush(): Boolean {
        val next = pending
        if (next == saved) return true
        if (!write(next)) return false
        saved = next
        return true
    }

    @Synchronized
    fun importProfiles(next: Profiles): Boolean {
        if (!write(next)) return false
        pending = next
        saved = next
        return true
    }
}
