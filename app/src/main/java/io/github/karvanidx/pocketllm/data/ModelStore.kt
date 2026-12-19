package io.github.karvanidx.pocketllm.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Owns the on-device model directory: download, resume, import, delete.
 *
 * Downloads land in a ".part" file and are renamed only after the GGUF magic is verified,
 * so a half-written file can never be selected by mistake.
 */
class ModelStore(private val context: Context) {

    val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun installedModels(): List<File> =
        modelsDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("gguf", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()

    fun installedBytes(): Long = installedModels().sumOf { it.length() }

    fun delete(file: File): Boolean = file.delete()

    /**
     * Downloads [spec], resuming a previous ".part" file when the server allows it.
     * [onProgress] receives (bytesReceived, totalBytes), where totalBytes is 0 if unknown.
     */
    suspend fun download(
        spec: ModelSpec,
        onProgress: (received: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val target = File(modelsDir, spec.fileName)
        if (target.isValidGguf()) return@withContext target

        val part = File(modelsDir, "${spec.fileName}.part")
        if (part.exists() && part.length() == 0L) part.delete()

        var existing = if (part.exists()) part.length() else 0L
        var connection = openConnection(spec.url, existing)

        // A stale or over-long .part cannot be resumed; start over. 416 is not exposed as a
        // constant on HttpURLConnection, only as a literal.
        if (connection.responseCode == HTTP_RANGE_NOT_SATISFIABLE) {
            connection.disconnect()
            part.delete()
            existing = 0L
            connection = openConnection(spec.url, 0L)
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Download failed: HTTP $code")

            val appending = existing > 0L && code == HttpURLConnection.HTTP_PARTIAL
            if (!appending && existing > 0L) {
                // Server ignored the Range header and will resend everything.
                part.delete()
                existing = 0L
            }

            val contentLength = connection.contentLengthLong
            val total = when {
                contentLength <= 0L -> 0L
                appending -> existing + contentLength
                else -> contentLength
            }

            connection.inputStream.use { input ->
                FileOutputStream(part, appending).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var received = if (appending) existing else 0L
                    onProgress(received, total)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        onProgress(received, total)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }

        if (!part.isValidGguf()) {
            part.delete()
            throw IOException("Downloaded file is not a GGUF model")
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            // Some filesystems refuse renames across mount points; fall back to a copy.
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        target
    }

    /** Copies a user-picked GGUF into the private model directory. */
    suspend fun importFrom(uri: Uri, onProgress: (received: Long, total: Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            val displayName = queryDisplayName(uri) ?: "imported.gguf"
            val safeName = displayName.substringAfterLast('/').ifBlank { "imported.gguf" }
            val fileName = if (safeName.endsWith(".gguf", true)) safeName else "$safeName.gguf"
            val target = File(modelsDir, fileName)
            val part = File(modelsDir, "$fileName.part")

            val total = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull() ?: 0L

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(part, false).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var received = 0L
                    onProgress(0L, total)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        onProgress(received, total)
                    }
                    output.flush()
                    output.fd.sync()
                }
            } ?: throw IOException("Cannot read the selected file")

            if (!part.isValidGguf()) {
                part.delete()
                throw IOException("Selected file is not a GGUF model")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target
        }

    private fun openConnection(url: String, startAt: Long): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 30_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "PocketLLM/0.1")
            if (startAt > 0L) setRequestProperty("Range", "bytes=$startAt-")
            connect()
        }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    }.getOrNull()
}

private const val HTTP_RANGE_NOT_SATISFIABLE = 416

private val GGUF_MAGIC = "GGUF".toByteArray(Charsets.US_ASCII)

internal fun File.isValidGguf(): Boolean {
    if (!exists() || length() < 16) return false
    val header = ByteArray(4)
    return runCatching {
        inputStream().use { it.read(header) }
        header.contentEquals(GGUF_MAGIC)
    }.getOrDefault(false)
}
