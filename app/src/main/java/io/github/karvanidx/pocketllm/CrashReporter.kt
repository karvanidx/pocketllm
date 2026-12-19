package io.github.karvanidx.pocketllm

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import io.github.karvanidx.pocketllm.data.SettingsStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes a crash dump to shared storage so a stack trace can be read without adb or a
 * logcat tool: `Download/pocketllm/crash/crash-<timestamp>.txt`.
 *
 * Scoped storage forbids plain file writes to Downloads on Android 10+, so the dump is
 * inserted through MediaStore there. Android 8-9 still uses a direct file write, which
 * is why the manifest declares legacy write permission with `maxSdkVersion="28"`.
 *
 * Every failure is swallowed: a crash reporter that throws while handling a crash is
 * worse than no crash reporter.
 */
object CrashReporter {

    private const val PUBLIC_DIR = "Download/pocketllm/crash"
    private const val MAX_STACK_CHARS = 20_000

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeDump(appContext, thread, throwable) }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
            }
        }
    }

    /** Returns the location that was written, or null if nothing could be saved. */
    fun writeDump(context: Context, thread: Thread, throwable: Throwable): String? {
        val report = buildReport(context, thread, throwable)
        val fileName = "crash-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) +
            ".txt"

        // Always keep a private copy: it works with no permissions at all and survives
        // whatever the media store decides to do.
        runCatching {
            val privateDir = File(context.filesDir, "crash").apply { mkdirs() }
            File(privateDir, fileName).writeText(report)
        }

        val publicPath = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeViaMediaStore(context, fileName, report)
            } else {
                writeLegacy(fileName, report)
            }
        }.getOrNull()

        return publicPath
    }

    private fun writeViaMediaStore(context: Context, fileName: String, report: String): String? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, PUBLIC_DIR)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return null

        resolver.openOutputStream(uri)?.use { stream ->
            stream.write(report.toByteArray())
            stream.flush()
        }

        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return "$PUBLIC_DIR/$fileName"
    }

    @Suppress("DEPRECATION")
    private fun writeLegacy(fileName: String, report: String): String? {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(downloads, "pocketllm/crash")
        if (!dir.exists() && !dir.mkdirs()) return null
        File(dir, fileName).writeText(report)
        return File(dir, fileName).absolutePath
    }

    private fun buildReport(context: Context, thread: Thread, throwable: Throwable): String {
        val stack = throwable.stackTraceToString().take(MAX_STACK_CHARS)
        val cause = throwable.cause
        val causeText = if (cause != null && cause !== throwable) {
            "\nCaused by: ${cause.javaClass.name}: ${cause.message}\n" +
                cause.stackTraceToString().take(MAX_STACK_CHARS)
        } else {
            ""
        }
        val settings = runCatching { SettingsStore(context).load() }.getOrNull()
        val memory = runCatching {
            val info = android.app.ActivityManager.MemoryInfo()
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.getMemoryInfo(info)
            "total=${info.totalMem / (1024 * 1024)}MB available=${info.availMem / (1024 * 1024)}MB lowMemory=${info.lowMemory}"
        }.getOrNull()

        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "unknown"

        return buildString {
            appendLine("PocketLLM crash report")
            appendLine("time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            appendLine()
            appendLine("app: $versionName (${context.packageName})")
            appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("soc: ${if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE}")
            appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("cores: ${Runtime.getRuntime().availableProcessors()}")
            appendLine("memory: ${memory ?: "unknown"}")
            appendLine()
            appendLine("settings: model=${settings?.modelPath ?: "none"} ctx=${settings?.contextSize} threads=${settings?.threads} temp=${settings?.temperature}")
            appendLine()
            appendLine("thread: ${thread.name}")
            appendLine("${throwable.javaClass.name}: ${throwable.message}")
            appendLine(stack)
            if (causeText.isNotEmpty()) {
                appendLine(causeText)
            }
        }
    }
}
