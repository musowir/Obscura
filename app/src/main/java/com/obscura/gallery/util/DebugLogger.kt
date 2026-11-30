package com.obscura.gallery.util

import android.content.Context
import android.net.Uri
import com.obscura.gallery.BuildConfig
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * In-memory thread-safe debug log collector for troubleshooting device-specific issues.
 * Only active in debug builds (BuildConfig.DEBUG == true); strictly inert in release.
 */
object DebugLogger {

    private const val MAX_ENTRIES = 1000
    private val logQueue = ConcurrentLinkedQueue<String>()
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(level: String, tag: String, message: String, throwable: Throwable? = null) {
        if (!BuildConfig.DEBUG) return

        val timestamp = dateFormat.format(Date())
        val errStr = if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            "\n" + sw.toString()
        } else ""

        val line = "[$timestamp] $level/$tag: $message$errStr"
        logQueue.add(line)
        while (logQueue.size > MAX_ENTRIES) {
            logQueue.poll()
        }

        try {
            when (level) {
                "E" -> android.util.Log.e("Obscura:$tag", message, throwable)
                "W" -> android.util.Log.w("Obscura:$tag", message, throwable)
                "I" -> android.util.Log.i("Obscura:$tag", message, throwable)
                else -> android.util.Log.d("Obscura:$tag", message, throwable)
            }
        } catch (_: Throwable) {}
    }

    fun d(tag: String, message: String) = log("D", tag, message)
    fun i(tag: String, message: String) = log("I", tag, message)
    fun w(tag: String, message: String, throwable: Throwable? = null) = log("W", tag, message, throwable)
    fun e(tag: String, message: String, throwable: Throwable? = null) = log("E", tag, message, throwable)

    fun getLogs(): String {
        return if (logQueue.isEmpty()) {
            "No debug logs recorded yet."
        } else {
            logQueue.joinToString("\n")
        }
    }

    fun clear() {
        logQueue.clear()
        d("DebugLogger", "Logs cleared by user")
    }

    fun exportToUri(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openOutputStream(uri)?.use { os ->
                OutputStreamWriter(os).use { writer ->
                    writer.write("=== OBSCURA DEBUG LOG DUMP ===\n")
                    writer.write("Export Time: ${Date()}\n")
                    writer.write("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
                    writer.write("Build Type: ${BuildConfig.BUILD_TYPE}\n")
                    writer.write("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (SDK ${android.os.Build.VERSION.SDK_INT})\n")
                    writer.write("==============================\n\n")
                    writer.write(getLogs())
                    writer.flush()
                }
            }
            true
        } catch (e: Exception) {
            e("DebugLogger", "Failed to export logs to URI: $uri", e)
            false
        }
    }
}
