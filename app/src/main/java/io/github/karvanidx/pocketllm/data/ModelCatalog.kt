package io.github.karvanidx.pocketllm.data

/**
 * A GGUF file we know how to fetch and how to reason about.
 *
 * [nLayers], [nKvHeads] and [headDim] are what make a real memory estimate possible:
 * the KV cache grows linearly with context length and is what pushes a phone over the
 * edge long before the weights do.
 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val family: String,
    val paramsBillions: Double,
    val quant: String,
    val sizeBytes: Long,
    val fileName: String,
    val url: String,
    val license: String,
    val nLayers: Int,
    val nKvHeads: Int,
    val headDim: Int,
    val trainedContext: Int,
    val note: String,
) {
    /** fp16 KV cache: 2 (K and V) * layers * kv heads * head dim * 2 bytes per token. */
    fun kvCacheBytes(contextSize: Int): Long =
        2L * nLayers * nKvHeads * headDim * 2L * contextSize

    val sizeMb: Long get() = sizeBytes / (1024 * 1024)
}

object ModelCatalog {

    /**
     * Every entry below was verified reachable and open (no Hugging Face auth) before being
     * added. Sizes are the published file sizes and are used for the fit estimate only;
     * downloads are validated by GGUF magic rather than by a hardcoded checksum.
     */
    val models: List<ModelSpec> = listOf(
        ModelSpec(
            id = "qwen2.5-0.5b-q4",
            displayName = "Qwen2.5 0.5B",
            family = "Qwen2.5",
            paramsBillions = 0.5,
            quant = "Q4_K_M",
            sizeBytes = 468L * 1024 * 1024,
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            license = "Apache-2.0",
            nLayers = 24,
            nKvHeads = 2,
            headDim = 64,
            trainedContext = 32768,
            note = "Fits almost anywhere. Fine for short answers, weak at reasoning.",
        ),
        ModelSpec(
            id = "llama3.2-1b-q4",
            displayName = "Llama 3.2 1B",
            family = "Llama 3.2",
            paramsBillions = 1.0,
            quant = "Q4_K_M",
            sizeBytes = 770L * 1024 * 1024,
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            license = "Llama 3.2 Community",
            nLayers = 16,
            nKvHeads = 8,
            headDim = 64,
            trainedContext = 131072,
            note = "Good English chat per byte, large trained context.",
        ),
        ModelSpec(
            id = "qwen2.5-1.5b-q4",
            displayName = "Qwen2.5 1.5B",
            family = "Qwen2.5",
            paramsBillions = 1.5,
            quant = "Q4_K_M",
            sizeBytes = 1065L * 1024 * 1024,
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            license = "Apache-2.0",
            nLayers = 28,
            nKvHeads = 2,
            headDim = 128,
            trainedContext = 32768,
            note = "Sweet spot for mid-range phones: competent and still fast.",
        ),
        ModelSpec(
            id = "llama3.2-3b-q4",
            displayName = "Llama 3.2 3B",
            family = "Llama 3.2",
            paramsBillions = 3.0,
            quant = "Q4_K_M",
            sizeBytes = 1925L * 1024 * 1024,
            fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            license = "Llama 3.2 Community",
            nLayers = 28,
            nKvHeads = 8,
            headDim = 128,
            trainedContext = 131072,
            note = "Noticeably better writing, needs 6 GB+ of headroom.",
        ),
        ModelSpec(
            id = "qwen2.5-3b-q4",
            displayName = "Qwen2.5 3B",
            family = "Qwen2.5",
            paramsBillions = 3.0,
            quant = "Q4_K_M",
            sizeBytes = 2007L * 1024 * 1024,
            fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
            license = "Apache-2.0",
            nLayers = 36,
            nKvHeads = 2,
            headDim = 128,
            trainedContext = 32768,
            note = "Strong multilingual and math for its size.",
        ),
        ModelSpec(
            id = "qwen3-4b-q4",
            displayName = "Qwen3 4B",
            family = "Qwen3",
            paramsBillions = 4.0,
            quant = "Q4_K_M",
            sizeBytes = 2381L * 1024 * 1024,
            fileName = "Qwen3-4B-Q4_K_M.gguf",
            url = "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
            license = "Apache-2.0",
            nLayers = 36,
            nKvHeads = 8,
            headDim = 128,
            trainedContext = 40960,
            note = "Best quality here; only pleasant on a flagship or with GPU offload.",
        ),
    )

    fun byId(id: String): ModelSpec? = models.firstOrNull { it.id == id }

    fun byFileName(name: String): ModelSpec? = models.firstOrNull { it.fileName == name }
}
