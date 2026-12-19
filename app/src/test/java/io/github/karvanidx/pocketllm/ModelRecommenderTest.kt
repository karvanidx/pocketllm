package io.github.karvanidx.pocketllm

import io.github.karvanidx.pocketllm.data.DeviceProfile
import io.github.karvanidx.pocketllm.data.ModelCatalog
import io.github.karvanidx.pocketllm.data.ModelRecommender
import io.github.karvanidx.pocketllm.data.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRecommenderTest {

    /** Redmi 13 (MT6769): 7.5 GB of RAM, but the scheduler hands this process 2 cores. */
    private val redmi13 = DeviceProfile(
        totalRamBytes = 7_833_036L * 1024,
        availableRamBytes = 3_000_000L * 1024,
        cpuCores = 2,
        physicalCores = 8,
        socModel = "MT6769",
        abi = "arm64-v8a",
        sdkInt = 35,
        gpuVendor = "ARM",
    )

    /** A modern flagship: 12 GB of RAM and 6 usable cores. */
    private val flagship = redmi13.copy(
        totalRamBytes = 12L * 1024 * 1024 * 1024,
        cpuCores = 6,
        socModel = "SM8650",
    )

    @Test
    fun `estimate reproduces the measured 51 tokens per second`() {
        val qwen15 = ModelCatalog.byId("qwen2.5-1.5b-q4")!!
        val tps = ModelRecommender.estimateTokensPerSecond(qwen15, cores = 2)
        // Measured on the real device with llama-cli: 5.1 tokens/s.
        assertEquals(5.1, tps, 0.3)
    }

    @Test
    fun `small model is recommended on a two core phone`() {
        val small = ModelCatalog.byId("qwen2.5-0.5b-q4")!!
        val result = ModelRecommender.evaluate(small, redmi13, contextSize = 4096)
        assertEquals(Verdict.RECOMMENDED, result.verdict)
    }

    @Test
    fun `four billion parameter model is not recommended on two cores`() {
        val large = ModelCatalog.byId("qwen3-4b-q4")!!
        val result = ModelRecommender.evaluate(large, redmi13, contextSize = 4096)
        assertTrue(result.verdict != Verdict.RECOMMENDED)
    }

    @Test
    fun `best pick for the reference phone is the largest model that stays fast`() {
        val best = ModelRecommender.best(ModelCatalog.models, redmi13, contextSize = 4096)
        assertEquals("qwen2.5-1.5b-q4", best?.spec?.id)
    }

    @Test
    fun `a flagship gets a larger recommendation than a mid ranger`() {
        val mid = ModelRecommender.best(ModelCatalog.models, redmi13, contextSize = 4096)!!
        val high = ModelRecommender.best(ModelCatalog.models, flagship, contextSize = 4096)!!
        assertTrue(high.spec.paramsBillions > mid.spec.paramsBillions)
    }

    @Test
    fun `context length raises the memory requirement`() {
        val model = ModelCatalog.byId("llama3.2-3b-q4")!!
        val small = ModelRecommender.requiredBytes(model, 1024)
        val large = ModelRecommender.requiredBytes(model, 8192)
        assertTrue(large > small)
    }

    @Test
    fun `no model is recommended when even the smallest does not fit`() {
        val tinyPhone = redmi13.copy(totalRamBytes = 512L * 1024 * 1024)
        val result = ModelRecommender.evaluate(
            ModelCatalog.byId("qwen2.5-0.5b-q4")!!,
            tinyPhone,
            contextSize = 4096,
        )
        assertEquals(Verdict.TOO_HEAVY, result.verdict)
    }
}
