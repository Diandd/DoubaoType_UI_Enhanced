package io.github.diandd.douimehook.wetype.hook

import android.content.Context
import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import io.github.diandd.douimehook.wetype.settings.WeTypeSettings
import io.github.diandd.douimehook.xposed.Log
import io.github.diandd.douimehook.xposed.hookBefore
import io.github.diandd.douimehook.xposed.loadClassOrNull
import java.lang.reflect.Modifier

internal enum class KeyTone(val file: String) {
    CLICK("click"), DELETE("delete"), ACTION("action")
}

// Only these four host categories actually play a sound. Leave NONE and future
// categories to Doubao. No key code, text or gesture is needed here.
internal fun doubaoKeyTone(category: String, volume: Float, ringerMode: Int): KeyTone? {
    if (ringerMode != AudioManager.RINGER_MODE_NORMAL || !volume.isFinite() || volume <= 0f) return null
    return when (category) {
        "KEYBOARD" -> KeyTone.CLICK
        "DELETE" -> KeyTone.DELETE
        "ENTRANCE", "FUNCTION" -> KeyTone.ACTION
        else -> null
    }
}

internal class KeySoundBank(assets: AssetManager) {
    private val pool = SoundPool.Builder()
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build())
        .setMaxStreams(5)
        .build()
    private val samples = IntArray(KeyTone.entries.size)

    init {
        try {
            for (tone in KeyTone.entries) {
                assets.openFd("sound/key_press_${tone.file}.wav").use { descriptor ->
                    samples[tone.ordinal] = pool.load(descriptor, 1)
                }
            }
        } catch (error: Exception) {
            pool.release()
            throw error
        }
    }

    // A zero stream ID means the sample is still loading or playback failed.
    // In either case allow the original sound for that press.
    fun play(tone: KeyTone, volume: Float): Boolean {
        val sample = samples[tone.ordinal]
        val gain = volume.coerceIn(0f, 1f)
        return sample != 0 && pool.play(sample, gain, gain, 1, 0, 1f) != 0
    }

    fun release() = pool.release()
}

internal object DoubaoKeySounds {
    private const val OWNER = "com.bytedance.android.input.keyboard.UserInteractiveManagerNext"
    private var source: AssetManager? = null
    @Volatile private var bank: KeySoundBank? = null

    fun install(context: Context, assets: AssetManager) {
        val manager = loadClassOrNull(OWNER) ?: return
        val category = loadClassOrNull("$OWNER\$KeySound")?.takeIf { it.isEnum } ?: return
        // Match the dedicated static playback method by signature. It is called
        // after the host's key sound switch, independently of its vibration path.
        val method = manager.declaredMethods.singleOrNull {
            Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(category, java.lang.Float.TYPE))
        } ?: return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        method.isAccessible = true
        method.hookBefore { param ->
            val sounds = bank ?: return@hookBefore
            if (!WeTypeSettings.readProfilesXposed().appleKeySounds) return@hookBefore
            val name = (param[0] as? Enum<*>)?.name ?: return@hookBefore
            val volume = param[1] as? Float ?: return@hookBefore
            val tone = doubaoKeyTone(name, volume, audio.ringerMode) ?: return@hookBefore
            if (sounds.play(tone, volume)) param.result = null
        }
        source = assets
        refresh()
    }

    // Warm up once on the IME lifecycle thread, never open assets per keystroke.
    fun refresh() {
        val assets = source ?: return
        if (!WeTypeSettings.readProfilesXposed().appleKeySounds) {
            closeBank()
        } else if (bank == null) {
            bank = runCatching { KeySoundBank(assets) }
                .onFailure { Log.e("Doubao: key sounds unavailable") }.getOrNull()
        }
    }

    private fun closeBank() {
        val previous = bank
        bank = null
        previous?.release()
    }

    fun release() {
        source = null
        closeBank()
    }
}
