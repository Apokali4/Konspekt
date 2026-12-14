package ru.apokali4.konspekt.diagnostics

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small persistent crash/startup journal, stored only in app-private storage. */
object AppDiagnostics {
    @Volatile private var appContext: Context? = null
    private const val FILE_NAME = "diagnostics.log"
    private const val MAX_BYTES = 512 * 1024

    fun install(context: Context) {
        appContext = context.applicationContext
        log("APP_START", "version=${runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()} sdk=${Build.VERSION.SDK_INT} device=${Build.MANUFACTURER} ${Build.MODEL}")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            log("FATAL", "thread=${thread.name}\n${error.stackTraceToString()}")
            previous?.uncaughtException(thread, error)
        }
    }

    @Synchronized fun log(tag: String, message: String) {
        val context = appContext ?: return
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            if (file.exists() && file.length() > MAX_BYTES) {
                val previous = File(context.filesDir, "$FILE_NAME.1")
                file.copyTo(previous, overwrite = true)
                file.writeText("")
            }
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            file.appendText("[$stamp] [$tag] $message\n")
        }
    }

    fun report(): String {
        val context = appContext ?: return "Диагностика ещё не инициализирована"
        val file = File(context.filesDir, FILE_NAME)
        return buildString {
            appendLine("KONSPEKT DIAGNOSTICS")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("App version: ${runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()}")
            appendLine()
            if (file.exists()) append(file.readText()) else appendLine("Log file is empty")
            val previous = File(context.filesDir, "$FILE_NAME.1")
            if (previous.exists()) {
                appendLine()
                appendLine("--- PREVIOUS LOG ---")
                append(previous.readText())
            }
        }
    }
}
