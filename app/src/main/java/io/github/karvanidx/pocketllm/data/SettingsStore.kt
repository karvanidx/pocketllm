package io.github.karvanidx.pocketllm.data

import android.content.Context

/**
 * User-tunable generation settings, persisted in SharedPreferences.
 */
data class GenerationSettings(
    val modelPath: String? = null,
    val contextSize: Int = 4096,
    val threads: Int = 0,
    val temperature: Float = 0.7f,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
) {
    companion object {
        const val MIN_CONTEXT = 1024
        const val MAX_CONTEXT = 8192
        const val DEFAULT_SYSTEM_PROMPT = "You are a helpful, concise assistant running on the user's phone."
    }
}

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): GenerationSettings = GenerationSettings(
        modelPath = prefs.getString(KEY_MODEL_PATH, null),
        contextSize = prefs.getInt(KEY_CONTEXT, 4096),
        threads = prefs.getInt(KEY_THREADS, 0),
        temperature = prefs.getFloat(KEY_TEMPERATURE, 0.7f),
        systemPrompt = prefs.getString(KEY_SYSTEM_PROMPT, GenerationSettings.DEFAULT_SYSTEM_PROMPT)
            ?: GenerationSettings.DEFAULT_SYSTEM_PROMPT,
    )

    fun save(settings: GenerationSettings) {
        prefs.edit()
            .putString(KEY_MODEL_PATH, settings.modelPath)
            .putInt(KEY_CONTEXT, settings.contextSize)
            .putInt(KEY_THREADS, settings.threads)
            .putFloat(KEY_TEMPERATURE, settings.temperature)
            .putString(KEY_SYSTEM_PROMPT, settings.systemPrompt)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "pocketllm_settings"
        const val KEY_MODEL_PATH = "model_path"
        const val KEY_CONTEXT = "context_size"
        const val KEY_THREADS = "threads"
        const val KEY_TEMPERATURE = "temperature"
        const val KEY_SYSTEM_PROMPT = "system_prompt"
    }
}
