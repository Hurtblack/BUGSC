package com.euedrc.bugsc.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.euedrc.bugsc.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device, current-day-only diagnostics intended for user-initiated support export.
 * Callers must still avoid passing credentials; [DiagnosticLogSanitizer] is a final safety net.
 */
object DiagnosticLog {
    private const val DIRECTORY = "diagnostics"
    private const val EXPORT_DIRECTORY = "diagnostic-export"
    // v2 stops legacy same-day files from retaining unredacted request paths after an update.
    private const val FILE_PREFIX = "scmobiglas-diagnostics-v2-"
    private const val MAX_FILE_BYTES = 1024 * 1024L
    private val lock = Any()
    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) {
        val app = context.applicationContext
        appContext = app
        runCatching {
            synchronized(lock) {
                val directory = File(app.filesDir, DIRECTORY).apply { mkdirs() }
                val todayName = currentFileName()
                directory.listFiles()?.filter { it.isFile && it.name != todayName }?.forEach { it.delete() }
                val exportDirectory = File(app.cacheDir, EXPORT_DIRECTORY).apply { mkdirs() }
                exportDirectory.listFiles()?.forEach { it.delete() }
            }
        }
        event(
            area = "app",
            action = "opened",
            outcome = "ready",
            details = mapOf(
                "version" to BuildConfig.VERSION_NAME,
                "flavor" to BuildConfig.FLAVOR,
                "android" to Build.VERSION.RELEASE,
                "sdk" to Build.VERSION.SDK_INT.toString(),
                "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "network" to networkType(app),
            ),
        )
    }

    fun event(
        area: String,
        action: String,
        outcome: String,
        details: Map<String, String> = emptyMap(),
    ) {
        val context = appContext ?: return
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val fields = buildList {
            add("time=$timestamp")
            add("area=${DiagnosticLogSanitizer.clean(area)}")
            add("action=${DiagnosticLogSanitizer.clean(action)}")
            add("outcome=${DiagnosticLogSanitizer.clean(outcome)}")
            details.toSortedMap().forEach { (key, value) ->
                add("${DiagnosticLogSanitizer.cleanKey(key)}=${DiagnosticLogSanitizer.cleanField(key, value)}")
            }
        }
        val line = fields.joinToString(" | ") + "\n"
        runCatching {
            synchronized(lock) {
                val file = currentFile(context)
                if (file.length() + line.toByteArray().size <= MAX_FILE_BYTES) {
                    file.appendText(line)
                }
            }
        }
    }

    fun exportCurrentDay(context: Context): File {
        if (appContext == null) initialize(context)
        return synchronized(lock) {
            val source = currentFile(context.applicationContext)
            val destination = File(
                File(context.cacheDir, EXPORT_DIRECTORY).apply { mkdirs() },
                currentFileName(),
            )
            destination.writeText(
                if (source.isFile) source.readText() else "当天暂无诊断事件\n",
            )
            destination
        }
    }

    private fun currentFile(context: Context): File =
        File(File(context.filesDir, DIRECTORY).apply { mkdirs() }, currentFileName())

    private fun currentFileName(): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "$FILE_PREFIX$day.log"
    }

    private fun networkType(context: Context): String = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return@runCatching "none"
        when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }.getOrDefault("unknown")
}

internal object DiagnosticLogSanitizer {
    private val email = Regex("""[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}""", RegexOption.IGNORE_CASE)
    private val sensitiveAssignment = Regex(
        """(?i)\b(token|cookie|password|passwd|authorization|csrf|captcha|verification|session|secret)\s*[:=]\s*[^\s|;,]+""",
    )
    private val bearer = Regex("""(?i)\bbearer\s+[A-Za-z0-9._~+/=-]+""")

    fun clean(value: String): String = value
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace(email, "[redacted-email]")
        .replace(bearer, "Bearer [redacted]")
        .replace(sensitiveAssignment) { "${it.groupValues[1]}=[redacted]" }
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(320)
        .ifBlank { "-" }

    fun cleanField(key: String, value: String): String {
        val normalized = cleanKey(key)
        val sensitive = normalized in setOf(
            "token", "cookie", "password", "passwd", "authorization", "csrf", "captcha",
            "verification", "session", "secret", "email", "challenge_id",
        ) || listOf(
            "_token", "_cookie", "_password", "_passwd", "_authorization", "_csrf", "_captcha",
            "_verification", "_session", "_secret", "_email", "_challenge_id",
        ).any(normalized::endsWith)
        return if (sensitive) "[redacted]" else clean(value)
    }

    fun cleanKey(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("""[^a-z0-9_.-]"""), "_")
        .take(48)
        .ifBlank { "detail" }
}
