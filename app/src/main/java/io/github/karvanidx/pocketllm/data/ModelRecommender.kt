package io.github.karvanidx.pocketllm.data

enum class Verdict { RECOMMENDED, USABLE, TOO_HEAVY }

data class Recommendation(
    val spec: ModelSpec,
    val verdict: Verdict,
    val requiredBytes: Long,
    val estimatedTokensPerSecond: Double,
    val reason: String,
)

/**
 * Picks models that fit *this* phone instead of trusting a spec sheet.
 *
 * The throughput model is memory-bandwidth bound, not FLOP bound, because that is what
 * dominates single-user token generation on a phone: every generated token requires
 * streaming the whole weight file through the CPU.
 *
 * Calibration: the reference measurement was Qwen2.5-1.5B Q4_K_M (1.065 GB of weights)
 * on 2 available cores at 5.1 tokens/s on a Redmi 13 (MediaTek MT6769). That implies an
 * effective 5.4 GB/s of usable bandwidth, which gives 5.4 / 1.065 = 5.1 tokens/s.
 * Bandwidth is then scaled sub-linearly with core count, since cores share the bus.
 */
object ModelRecommender {

    /** Effective bandwidth at the 2-core calibration point, in GB/s. */
    private const val BASE_BANDWIDTH_GBPS = 5.4
    private const val BASE_CORES = 2.0
    private const val CORE_SCALING_EXPONENT = 0.75

    /** Tokenizer, sampler, context bookkeeping and the ggml graph buffers. */
    private const val RUNTIME_OVERHEAD_BYTES = 400L * 1024 * 1024

    /** Weights are mmapped but the loader still needs slack for transients. */
    private const val WEIGHT_SLACK_FACTOR = 1.05

    /** Below this, chatting feels broken rather than slow. */
    private const val USABLE_TPS = 4.0

    /** Below this, a reply takes longer than the user's patience. */
    private const val PAINFUL_TPS = 1.5

    fun estimateTokensPerSecond(spec: ModelSpec, cores: Int): Double {
        val weightsGb = spec.sizeBytes / 1024.0 / 1024.0 / 1024.0
        if (weightsGb <= 0.0) return 0.0
        val bandwidth = BASE_BANDWIDTH_GBPS *
            Math.pow(cores.coerceAtLeast(1) / BASE_CORES, CORE_SCALING_EXPONENT)
        return bandwidth / weightsGb
    }

    fun requiredBytes(spec: ModelSpec, contextSize: Int): Long =
        (spec.sizeBytes * WEIGHT_SLACK_FACTOR).toLong() +
            spec.kvCacheBytes(contextSize) +
            RUNTIME_OVERHEAD_BYTES

    fun evaluate(spec: ModelSpec, profile: DeviceProfile, contextSize: Int): Recommendation {
        val required = requiredBytes(spec, contextSize)
        val budget = profile.usableRamBytes
        val tps = estimateTokensPerSecond(spec, profile.cpuCores)

        val verdict = when {
            required > budget -> Verdict.TOO_HEAVY
            tps >= USABLE_TPS -> Verdict.RECOMMENDED
            tps >= PAINFUL_TPS -> Verdict.USABLE
            else -> Verdict.TOO_HEAVY
        }

        val reason = when (verdict) {
            Verdict.TOO_HEAVY -> if (required > budget) {
                "Needs ${mb(required)} MB, this phone can spare about ${mb(budget)} MB " +
                    "at ${contextSize} tokens of context."
            } else {
                "Would run at roughly ${oneDecimal(tps)} tokens/s - too slow to hold a conversation."
            }

            Verdict.USABLE ->
                "Fits, but expect about ${oneDecimal(tps)} tokens/s. Best kept to short replies."

            Verdict.RECOMMENDED ->
                "Fits in ${mb(required)} MB and should reach about ${oneDecimal(tps)} tokens/s " +
                    "on ${profile.cpuCores} core${if (profile.cpuCores == 1) "" else "s"}."
        }

        return Recommendation(spec, verdict, required, tps, reason)
    }

    /** Best quality that still runs well, falling back to the fastest thing that fits. */
    fun recommend(
        models: List<ModelSpec>,
        profile: DeviceProfile,
        contextSize: Int,
    ): List<Recommendation> {
        val evaluated = models.map { evaluate(it, profile, contextSize) }
        return evaluated.sortedWith(
            compareByDescending<Recommendation> { it.verdict == Verdict.RECOMMENDED }
                .thenByDescending { it.verdict == Verdict.USABLE }
                .thenByDescending { if (it.verdict == Verdict.TOO_HEAVY) it.estimatedTokensPerSecond else it.spec.paramsBillions }
                .thenByDescending { it.spec.paramsBillions },
        )
    }

    fun best(models: List<ModelSpec>, profile: DeviceProfile, contextSize: Int): Recommendation? {
        val evaluated = models.map { evaluate(it, profile, contextSize) }
        return evaluated
            .filter { it.verdict == Verdict.RECOMMENDED }
            .maxByOrNull { it.spec.paramsBillions }
            ?: evaluated.filter { it.verdict == Verdict.USABLE }.maxByOrNull { it.estimatedTokensPerSecond }
    }

    private fun mb(bytes: Long): Long = bytes / (1024 * 1024)

    private fun oneDecimal(value: Double): String = String.format("%.1f", value)
}
