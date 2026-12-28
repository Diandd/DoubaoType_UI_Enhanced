package io.github.diandd.douimehook.wetype.graphics

/** One set of candidate paint rules for the host and the settings sample. */
internal object CandidateAppearance {
    fun fill(dark: Boolean, opacity: Int): Int =
        (opacity.coerceIn(0, 255) shl 24) or (if (dark) 0x343434 else 0xffffff)

    fun radius(corner: Float, density: Float): Float = corner * density / 3f

    fun pronunciation(accent: Int): Int =
        (accent and 0x00ffffff) or (((accent ushr 24) * 4 / 5) shl 24)
}
