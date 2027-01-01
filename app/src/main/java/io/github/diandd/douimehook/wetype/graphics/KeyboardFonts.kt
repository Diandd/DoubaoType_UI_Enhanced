package io.github.diandd.douimehook.wetype.graphics

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.net.Uri
import android.provider.OpenableColumns
import io.github.diandd.douimehook.wetype.settings.KeyFont
import io.github.diandd.douimehook.wetype.settings.KeyFontMode
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Settings and IME run in different processes of the same host. Publish the
 * validated file before saving its identifier so the IME never opens a partial font. */
internal object KeyboardFonts {
    private const val LIMIT = 32 * 1024 * 1024
    private const val COLLECTION = 0x74746366 // ttcf
    private const val OPENTYPE = 0x4f54544f // OTTO
    private const val TRUETYPE = 0x00010000
    private data class Loaded(val id: String, val face: Typeface?)
    @Volatile private var last: Loaded? = null

    private fun directory(context: Context) = File(context.noBackupFilesDir, "douime-key-fonts")

    fun resolve(context: Context, font: KeyFont): Typeface? {
        when (font.mode) {
            KeyFontMode.SF_PRO -> return null
            KeyFontMode.SYSTEM -> return Typeface.DEFAULT
            KeyFontMode.CUSTOM -> Unit
        }
        last?.let { if (it.id == font.fileId) return it.face }
        val face = runCatching { load(File(directory(context), font.fileId)) }.getOrNull()
        last = Loaded(font.fileId, face)
        return face
    }

    private fun load(file: File): Typeface {
        require(file.length() in 12L..LIMIT.toLong())
        RandomAccessFile(file, "r").use { input ->
            var signature = input.readInt()
            if (signature == COLLECTION) {
                input.seek(8)
                require(input.readInt() > 0)
                input.seek(input.readInt().toLong())
                signature = input.readInt()
            }
            require(signature == TRUETYPE || signature == OPENTYPE)
        }
        val face = Font.Builder(file).build()
        return Typeface.CustomFallbackBuilder(FontFamily.Builder(face).build())
            .setSystemFallback("sans-serif")
            .setStyle(face.style)
            .build()
    }

    /** Called on an IO dispatcher. A document grant is needed only during the copy. */
    fun importFile(context: Context, uri: Uri, keep: Set<String>): KeyFont {
        require(uri.scheme == "content")
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull().orEmpty().substringAfterLast('/').filterNot(Char::isISOControl).take(96)
        val dir = directory(context)
        check(dir.isDirectory || dir.mkdirs())
        val temp = File.createTempFile("import-", ".tmp", dir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= LIMIT)
                        hash.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            val face = load(temp)
            val id = hash.digest().toHexString()
            val target = File(dir, id)
            check(temp.renameTo(target))
            last = Loaded(id, face)
            // Keep the current selection and every font still reachable by Undo.
            dir.listFiles()?.forEach {
                if (it != target && KeyFont.isFileId(it.name) && it.name !in keep) it.delete()
            }
            return KeyFont(KeyFontMode.CUSTOM, id, name)
        } finally {
            temp.delete()
        }
    }
}
