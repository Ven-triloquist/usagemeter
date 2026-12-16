package dev.usagemeter

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Diagnostic log kept in the app's own files (last ~1000 lines). Settings → Log shows it and
 * can save it to Downloads. Never write cookies or other secrets here.
 */
object AppLog {
    private const val MAX_LINES = 1000
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
    private var file: File? = null

    fun init(ctx: Context) {
        if (file == null) file = File(ctx.filesDir, "log.txt")
    }

    @Synchronized
    fun add(message: String) {
        val f = file ?: return
        runCatching {
            f.appendText("${LocalDateTime.now().format(stamp)}  $message\n")
            if (f.length() > 200_000) {
                val keep = f.readLines().takeLast(MAX_LINES)
                f.writeText(keep.joinToString("\n", postfix = "\n"))
            }
        }
    }

    @Synchronized
    fun lines(): List<String> = runCatching { file?.readLines()?.takeLast(MAX_LINES) }.getOrNull() ?: emptyList()

    @Synchronized
    fun clear() {
        runCatching { file?.writeText("") }
    }

    /** Writes the log to Downloads and returns the file name, or null when it failed. */
    fun saveToDownloads(ctx: Context): String? {
        val name = "UsageMeter-log-" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")) + ".txt"
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(lines().joinToString("\n").toByteArray())
            }
            name
        }.getOrNull()
    }
}
