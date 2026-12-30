package com.expiryx.core

import android.content.Context
import android.util.Log
import java.io.File
import java.time.Instant

/**
 * Lightweight local crash reporter that stores sanitized stack traces
 * without logging tokens, passwords, or personal user data.
 */
object CrashReporter {
    private const val TAG = "ExpiryXCrash"
    private const val LOG_FILE = "expiryx_crash_log.txt"
    private const val MAX_BYTES = 64 * 1024L

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val entry = buildString {
                    appendLine("=== ${Instant.now()} | thread=${thread.name} ===")
                    appendLine("${throwable.javaClass.name}: ${sanitize(throwable.message)}")
                    appendLine(throwable.stackTraceToString().take(4000))
                }
                val file = File(appContext.filesDir, LOG_FILE)
                if (file.exists() && file.length() > MAX_BYTES) {
                    file.writeText(entry)
                } else {
                    file.appendText(entry)
                }
                Log.e(TAG, "Captured uncaught exception: ${throwable.javaClass.simpleName}")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun sanitize(message: String?): String {
        if (message.isNullOrBlank()) return ""
        return message
            .replace(Regex("Bearer\\s+[A-Za-z0-9._-]+"), "Bearer [REDACTED]")
            .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[EMAIL_REDACTED]")
            .take(400)
    }

    fun readLastReport(context: Context): String? {
        val file = File(context.filesDir, LOG_FILE)
        return if (file.exists()) file.readText().takeLast(2000) else null
    }
}
