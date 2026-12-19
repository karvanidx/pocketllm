package io.github.karvanidx.pocketllm

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import io.github.karvanidx.pocketllm.data.DeviceProfile
import io.github.karvanidx.pocketllm.data.DeviceProfiler
import io.github.karvanidx.pocketllm.data.GenerationSettings
import io.github.karvanidx.pocketllm.data.ModelSpec
import io.github.karvanidx.pocketllm.data.ModelStore
import io.github.karvanidx.pocketllm.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Role { USER, ASSISTANT }

data class ChatMessage(val id: Long, val role: Role, val text: String)

data class DownloadState(
    val received: Long = 0L,
    val total: Long = 0L,
    val error: String? = null,
) {
    val fraction: Float
        get() = if (total > 0L) (received.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    val isActive: Boolean get() = error == null
}

/**
 * Single source of truth for the app: the engine, the model directory and the settings.
 *
 * One ViewModel rather than three because chat, catalog and settings all read the same
 * engine state, and splitting them would only add plumbing.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val engine: InferenceEngine = AiChat.getInferenceEngine(application)
    private val store = ModelStore(application)
    private val settingsStore = SettingsStore(application)

    val deviceProfile: DeviceProfile = DeviceProfiler.probe(application)

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<GenerationSettings> = _settings.asStateFlow()

    private val _installed = MutableStateFlow<List<File>>(emptyList())
    val installed: StateFlow<List<File>> = _installed.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    private val _busyMessage = MutableStateFlow<String?>(null)
    val busyMessage: StateFlow<String?> = _busyMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _benchmarkResult = MutableStateFlow<String?>(null)
    val benchmarkResult: StateFlow<String?> = _benchmarkResult.asStateFlow()

    /** Engine lifecycle state, surfaced verbatim so the UI can show what the native code is doing. */
    val engineState: StateFlow<InferenceEngine.State> = engine.state

    private var nextMessageId = 0L
    private var generationJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()

    private val _loadedContext = MutableStateFlow<Int?>(null)

    /** Context size the loaded model actually uses, so settings can flag "needs reload". */
    val loadedContext: StateFlow<Int?> = _loadedContext.asStateFlow()

    val activeModelFile: File?
        get() = _settings.value.modelPath?.let { File(it) }?.takeIf { it.exists() }

    val activeModelName: String?
        get() = activeModelFile?.name

    init {
        refreshInstalled()
        // Re-load the previously selected model so a restart feels continuous.
        activeModelFile?.let { loadModel(it) }
    }

    // ---------------------------------------------------------------- models

    fun refreshInstalled() {
        _installed.value = store.installedModels()
    }

    fun download(spec: ModelSpec) {
        if (downloadJobs[spec.id]?.isActive == true) return
        _downloads.value = _downloads.value + (spec.id to DownloadState())
        downloadJobs[spec.id] = viewModelScope.launch {
            try {
                val file = store.download(spec) { received, total ->
                    _downloads.value = _downloads.value + (
                        spec.id to DownloadState(received = received, total = total)
                        )
                }
                _downloads.value = _downloads.value - spec.id
                refreshInstalled()
                loadModel(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.reportError(getApplication(), "download ${spec.id}", e)
                _downloads.value = _downloads.value + (
                    spec.id to DownloadState(error = e.message ?: "Download failed")
                    )
            } finally {
                downloadJobs.remove(spec.id)
            }
        }
    }

    /** Cancelling keeps the ".part" file, so resuming later continues where it stopped. */
    fun cancelDownload(spec: ModelSpec) {
        downloadJobs.remove(spec.id)?.cancel()
        _downloads.value = _downloads.value - spec.id
        refreshInstalled()
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            _busyMessage.value = "Importing model..."
            try {
                val file = store.importFrom(uri) { received, total ->
                    _busyMessage.value = if (total > 0) {
                        "Importing model: ${(received * 100 / total)}%"
                    } else {
                        "Importing model: ${received / (1024 * 1024)} MB"
                    }
                }
                refreshInstalled()
                loadModel(file)
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Import failed"
            } finally {
                _busyMessage.value = null
            }
        }
    }

    fun deleteModel(file: File) {
        viewModelScope.launch {
            _busyMessage.value = "Deleting..."
            try {
                if (file.absolutePath == _settings.value.modelPath) {
                    // Join, not just cancel: a running generation still holds the native
                    // dispatcher and cleanUp would race it. Unload before deleting
                    // because the native side mmaps the file.
                    generationJob?.cancelAndJoin()
                    generationJob = null
                    withContext(Dispatchers.IO) { runCatching { engine.cleanUp() } }
                    _loadedContext.value = null
                    updateSettings { it.copy(modelPath = null) }
                }
                withContext(Dispatchers.IO) { store.delete(file) }
                refreshInstalled()
            } finally {
                _busyMessage.value = null
            }
        }
    }

    // ---------------------------------------------------------------- engine

    fun loadModel(file: File) {
        viewModelScope.launch {
            _errorMessage.value = null
            _benchmarkResult.value = null
            try {
                // Anything other than Initialized means something is resident or stuck
                // (including Error after a failed system prompt). Reset before loading.
                if (engine.state.value !is InferenceEngine.State.Initialized) {
                    _busyMessage.value = "Unloading previous model..."
                    withContext(Dispatchers.IO) { runCatching { engine.cleanUp() } }
                }
                val s = _settings.value
                engine.configure(
                    InferenceEngine.Config(
                        contextSize = s.contextSize,
                        threads = s.threads,
                        temperature = s.temperature,
                    ),
                )
                _busyMessage.value = "Loading ${file.name}..."
                engine.loadModel(file.absolutePath)
                engine.setSystemPrompt(s.systemPrompt.ifBlank { GenerationSettings.DEFAULT_SYSTEM_PROMPT })
                updateSettings { it.copy(modelPath = file.absolutePath) }
                _loadedContext.value = s.contextSize
                _messages.value = emptyList()
            } catch (e: Exception) {
                // Non-fatal, but still worth a file: this is how a phone without adb
                // reports why a model refused to load.
                CrashReporter.reportError(
                    getApplication(),
                    label = "loadModel ${file.name}",
                    throwable = e,
                    detail = "engine state: ${engine.state.value}",
                )
                _errorMessage.value = e.message ?: "Failed to load model"
            } finally {
                _busyMessage.value = null
            }
        }
    }

    fun unload() {
        generationJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { engine.cleanUp() } }
            _loadedContext.value = null
            updateSettings { it.copy(modelPath = null) }
        }
    }

    fun runBenchmark() {
        viewModelScope.launch {
            _benchmarkResult.value = null
            _busyMessage.value = "Benchmarking..."
            try {
                val result = engine.bench(pp = 64, tg = 32, pl = 1, nr = 1)
                _benchmarkResult.value = result
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Benchmark failed"
            } finally {
                _busyMessage.value = null
            }
        }
    }

    // ---------------------------------------------------------------- chat

    fun sendMessage(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty()) return
        if (!engine.state.value.isModelLoaded) {
            _errorMessage.value = "Load a model first."
            return
        }
        if (generationJob?.isActive == true) return

        _messages.value = _messages.value + ChatMessage(nextMessageId++, Role.USER, prompt)
        _streamingText.value = ""

        generationJob = viewModelScope.launch {
            val collected = StringBuilder()
            try {
                engine.sendUserPrompt(prompt).collect { token ->
                    collected.append(token)
                    _streamingText.value = collected.toString()
                }
            } catch (e: CancellationException) {
                // User pressed stop: keep whatever was generated.
            } catch (e: Exception) {
                CrashReporter.reportError(getApplication(), "generate", e)
                _errorMessage.value = e.message ?: "Generation failed"
            } finally {
                val text = collected.toString()
                _streamingText.value = ""
                if (text.isNotBlank()) {
                    _messages.value = _messages.value + ChatMessage(nextMessageId++, Role.ASSISTANT, text)
                }
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
    }

    fun clearChat() {
        _messages.value = emptyList()
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    // ---------------------------------------------------------------- settings

    fun updateSettings(transform: (GenerationSettings) -> GenerationSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        settingsStore.save(updated)
    }

    /** Settings that shape the native context only take effect on the next load. */
    fun applySettingsAndReload() {
        activeModelFile?.let { loadModel(it) }
    }

    override fun onCleared() {
        generationJob?.cancel()
        downloadJobs.values.forEach { it.cancel() }
        super.onCleared()
    }
}
