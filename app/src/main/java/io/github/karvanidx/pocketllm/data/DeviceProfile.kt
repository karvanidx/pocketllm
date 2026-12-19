package io.github.karvanidx.pocketllm.data

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14
import android.os.Build
import java.io.File

/**
 * What this phone can actually do, measured rather than assumed.
 *
 * The interesting number is [cpuCores]: Android reports the physical core count through
 * [physicalCores], but the scheduler often only lets an app run on a subset. A phone can
 * advertise eight cores and hand this process two, which changes every throughput estimate.
 */
data class DeviceProfile(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val cpuCores: Int,
    val physicalCores: Int,
    val socModel: String,
    val abi: String,
    val sdkInt: Int,
    val gpuVendor: String?,
) {
    /** How much RAM we are willing to hand to model weights + KV cache + runtime. */
    val usableRamBytes: Long
        get() = (totalRamBytes * RAM_BUDGET_RATIO).toLong()

    /**
     * Threads to give llama.cpp when the user leaves the setting on auto. Uses every core
     * the scheduler grants us up to four: past that, single-stream decode on a phone gains
     * little and starts to contend. Matches resolve_threads() in the native engine.
     */
    val recommendedThreads: Int
        get() = cpuCores.coerceIn(1, 4)

    val totalRamGb: Double get() = totalRamBytes / 1024.0 / 1024.0 / 1024.0

    val summary: String
        get() = buildString {
            append(socModel.ifBlank { "Unknown SoC" })
            append(" - ")
            append(if (cpuCores == physicalCores) "$cpuCores cores" else "$cpuCores of $physicalCores cores")
            append(" - ")
            append(String.format("%.1f GB RAM", totalRamGb))
            if (!gpuVendor.isNullOrBlank()) {
                append(" - ")
                append(gpuVendor)
            }
        }

    companion object {
        /** Android kills apps long before RAM is full; leave headroom for the system. */
        const val RAM_BUDGET_RATIO = 0.45

        /** Beyond this, added threads cost more in cache contention than they return. */
        const val MAX_THREADS = 8
    }
}

object DeviceProfiler {

    fun probe(context: Context): DeviceProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)

        return DeviceProfile(
            totalRamBytes = memoryInfo.totalMem,
            availableRamBytes = memoryInfo.availMem,
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            physicalCores = physicalCoreCount(),
            socModel = socModel(),
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            gpuVendor = gpuVendor(),
        )
    }

    private fun physicalCoreCount(): Int =
        File("/sys/devices/system/cpu").listFiles()
            ?.count { it.name.matches(Regex("cpu[0-9]+")) }
            ?.takeIf { it > 0 }
            ?: Runtime.getRuntime().availableProcessors()

    private fun socModel(): String = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !Build.SOC_MODEL.isNullOrBlank() ->
            Build.SOC_MODEL.orEmpty()
        !Build.HARDWARE.isNullOrBlank() -> Build.HARDWARE
        else -> Build.MANUFACTURER + " " + Build.MODEL
    }

    /**
     * EGL vendor is readable without a rendering surface, so this stays cheap and safe.
     * It is only used to describe the device, never to decide GPU offload is available.
     */
    private fun gpuVendor(): String? = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        val vendor = EGL14.eglQueryString(display, EGL14.EGL_VENDOR)
        EGL14.eglTerminate(display)
        vendor
    }.getOrNull()
}
