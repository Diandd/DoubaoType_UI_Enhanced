package io.github.diandd.douimehook.wetype.settings

import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Profiles
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings.Snapshot

/**
 * Keep version 1 files and JSON readable in both directions. Only a shared field
 * that disagrees between legacy profiles falls back to its own default.
 */
internal fun Profiles.withSharedAppearance(): Profiles {
    val defaults = WeTypeSettings.defaultSnapshot(false)
    fun <T> shared(field: (Snapshot) -> T): T {
        val value = field(light)
        return if (value == field(dark)) value else field(defaults)
    }

    val material = shared { it.glassOverrides.copy(blurRadii = null) }
    fun Snapshot.merge() = copy(
        cornerRadius = shared(Snapshot::cornerRadius),
        keyCornerRadius = shared(Snapshot::keyCornerRadius),
        candidateBackgroundCorner = shared(Snapshot::candidateBackgroundCorner),
        candidateBackgroundLeftMarginDp = shared(Snapshot::candidateBackgroundLeftMarginDp),
        candidatePinyinLeftMarginDp = shared(Snapshot::candidatePinyinLeftMarginDp),
        edgeHighlightEnabled = shared(Snapshot::edgeHighlightEnabled),
        edgeHighlightIntensity = shared(Snapshot::edgeHighlightIntensity),
        customIconPath = shared(Snapshot::customIconPath),
        iconScale = shared(Snapshot::iconScale),
        hyperMaterialEnabled = shared(Snapshot::hyperMaterialEnabled),
        glassOverrides = material.copy(blurRadii = glassOverrides.blurRadii)
    )
    return copy(light = light.merge(), dark = dark.merge())
}
