package bd.hvps.app

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DebugLog {
    private const val TAG = "HVPS_DEBUG"
    private const val MAX_ENTRIES = 200
    private val entries = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(category: String, message: String) {
        val line = "[${fmt.format(Date())}] [$category] $message"
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(line)
        Log.d(TAG, line)
    }

    @Synchronized
    fun error(category: String, message: String, err: Throwable? = null) {
        val trace = err?.let { "\n  ${it::class.java.simpleName}: ${it.message}\n  ${it.stackTraceToString().lines().take(6).joinToString("\n  ")}" }.orEmpty()
        val line = "[${fmt.format(Date())}] [$category/ERR] $message$trace"
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(line)
        Log.e(TAG, line, err)
    }

    @Synchronized
    fun allText(): String = if (entries.isEmpty()) "No debug logs yet." else entries.joinToString("\n\n")

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
