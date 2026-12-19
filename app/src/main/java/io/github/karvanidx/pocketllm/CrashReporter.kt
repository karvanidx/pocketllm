package io.github.karvanidx.pocketllm

import android.app.ActivityManager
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
 * Writes readable diagnostics to shared storage so a failure can be understood without adb:
 * `Download/pocketllm/crash/crash-*.txt` for uncaught exceptions and `error-*.txt` for
 * failures the app caught and recovered from.
 *
 * Scoped storage forbids plain file writes to Downloads on Android 10+, so dumps are inserted
 * through MediaStore there. Android 8-9 still uses a direct file write, which is why the
 * manifest declares legacy write permission with `maxSdkVersion="28"`.
 *
 * Every failure is swallowed: a crash reporter that throws while handling a crash is worse
 * than no crash reporter.
 */
object CrashReporter {

    private const val PUBLIC_DIR = "Download/pocketllm/crash"
    private const val MAX_STACK_CHARS = 20_000

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val report = buildReport(appContext, thread, throwable)
                writeText(appContext, "crash-${stamp()}.txt", report)
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
            }
        }
    }

    /**
     * Records a failure the app survived, such as a model that refused to load. Returns the
     * public path it was written to, or null if only the private copy succeeded.
     */
    fun reportError(
        context: Context,
        label: String,
        throwable: Throwable? = null,
        detail: String = "",
    ): String? = runCatching {
        val appContext = context.applicationContext
        val report = buildString {
            appendLine("PocketLLM error report")
            appendLine("label: $label")
            appendLine("time: ${timestamp()}")
            appendLine()
            appendLine(deviceHeader(appContext))
            if (throwable != null) {
                appendLine("exception: ${throwable.javaClass.name}: ${throwable.message}")
                appendLine(throwable.stackTraceToString().take(MAX_STACK_CHARS))
            }
            if (detail.isNotBlank()) {
                appendLine()
                appendLine(detail)
            }
        }
        writeText(appContext, "error-${stamp()}.txt", report)
    }.getOrNull()

    /** Writes [text] to the private crash directory and, best effort, to shared storage. */
    fun writeText(context: Context, fileName: String, text: String): String? {
        val appContext = context.applicationContext

        // The private copy needs no permission and always works.
        runCatching {
            val privateDir = File(appContext.filesDir, "crash").apply { mkdirs() }
            File(privateDir, fileName).writeText(text)
        }

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeViaMediaStore(appContext, fileName, text)
            } else {
                writeLegacy(fileName, text)
            }
        }.getOrNull()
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
        val settings = runCatching { SettingsStore(context).load() }.getOrNull()
        val cause = throwable.cause
        val causeText = if (cause != null && cause !== throwable) {
            "\nCaused by: ${cause.javaClass.name}: ${cause.message}\n" +
                cause.stackTraceToString().take(MAX_STACK_CHARS)
        } else {
            ""
        }

        return buildString {
            appendLine("PocketLLM crash report")
            appendLine("time: ${timestamp()}")
            appendLine()
            appendLine(deviceHeader(context))
            appendLine(
                "settings: model=${settings?.modelPath ?: "none"} ctx=${settings?.contextSize} " +
                    "threads=${settings?.threads} temp=${settings?.temperature}"
            )
            appendLine()
            appendLine("thread: ${thread.name}")
            appendLine("${throwable.javaClass.name}: ${throwable.message}")
            appendLine(throwable.stackTraceToString().take(MAX_STACK_CHARS))
            if (causeText.isNotEmpty()) appendLine(causeText)
        }
    }

    private fun deviceHeader(context: Context): String = buildString {
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "unknown"
        val memory = runCatching {
            val info = ActivityManager.MemoryInfo()
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.getMemoryInfo(info)
            "total=${info.totalMem / (1024 * 1024)}MB available=${info.availMem / (1024 * 1024)}MB " +
                "lowMemory=${info.lowMemory}"
        }.getOrNull() ?: "unknown"
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL
        } else {
            Build.HARDWARE
        }

        appendLine("app: $versionName (${context.packageName})")
        appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        appendLine("soc: $soc")
        appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("cores: ${Runtime.getRuntime().availableProcessors()}")
        appendLine("memory: $memory")
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun stamp(): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
}
