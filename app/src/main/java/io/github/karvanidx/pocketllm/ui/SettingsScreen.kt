package io.github.karvanidx.pocketllm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import io.github.karvanidx.pocketllm.AppViewModel
import io.github.karvanidx.pocketllm.data.GenerationSettings
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: AppViewModel) {
    val settings by viewModel.settings.collectAsState()
    val engineState by viewModel.engineState.collectAsState()
    val benchmark by viewModel.benchmarkResult.collectAsState()
    val loadedContext by viewModel.loadedContext.collectAsState()
    val profile = viewModel.deviceProfile

    val modelLoaded = engineState.isModelLoaded
    val needsReload = modelLoaded && loadedContext != null && loadedContext != settings.contextSize

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Settings") })
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Generation", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))

                    SettingSlider(
                        label = "Context size",
                        valueText = "${settings.contextSize} tokens",
                        detail = "More context costs RAM and slows prompt reading.",
                        current = settings.contextSize.toFloat(),
                        range = GenerationSettings.MIN_CONTEXT.toFloat()..GenerationSettings.MAX_CONTEXT.toFloat(),
                        steps = 6,
                        onChange = { raw ->
                            val rounded = ((raw / 1024f).roundToInt() * 1024)
                                .coerceIn(GenerationSettings.MIN_CONTEXT, GenerationSettings.MAX_CONTEXT)
                            viewModel.updateSettings { it.copy(contextSize = rounded) }
                        },
                    )

                    val maxThreads = profile.cpuCores.coerceAtLeast(1)
                    SettingSlider(
                        label = "Threads",
                        valueText = if (settings.threads == 0) {
                            "Auto (${profile.recommendedThreads})"
                        } else {
                            settings.threads.toString()
                        },
                        detail = "This phone reports $maxThreads usable cores. Auto leaves one for the UI.",
                        current = settings.threads.toFloat(),
                        range = 0f..maxThreads.toFloat(),
                        steps = (maxThreads - 1).coerceAtLeast(0),
                        onChange = { raw ->
                            viewModel.updateSettings { it.copy(threads = raw.roundToInt()) }
                        },
                    )

                    OutlinedButton(
                        onClick = { viewModel.applySettingsAndReload() },
                        enabled = modelLoaded,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (needsReload) "Reload to apply context change" else "Reload model")
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Sampling", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SettingSlider(
                        label = "Temperature",
                        valueText = String.format("%.2f", settings.temperature),
                        detail = "Lower is more predictable, higher is more varied.",
                        current = settings.temperature,
                        range = 0f..1.5f,
                        steps = 0,
                        onChange = { raw ->
                            viewModel.updateSettings { it.copy(temperature = raw) }
                        },
                    )
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("System prompt", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = settings.systemPrompt,
                        onValueChange = { value ->
                            viewModel.updateSettings { it.copy(systemPrompt = value) }
                        },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Takes effect the next time a model loads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Measure", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Run llama.cpp's own benchmark on the loaded model. This is the " +
                            "ground truth; the estimates in the Models tab are only predictions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.runBenchmark() },
                        enabled = engineState is InferenceEngine.State.ModelReady,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Benchmark this model")
                    }
                    benchmark?.let { result ->
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = result,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("Danger zone", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.unload() },
                            // Also enabled after a failed load: resetting the error state is
                            // the only way out of it.
                            enabled = modelLoaded || engineState is InferenceEngine.State.Error,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Unload")
                        }
                        OutlinedButton(
                            onClick = { viewModel.clearChat() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Clear chat")
                        }
                    }
                }
            }

            Text(
                text = "PocketLLM runs llama.cpp entirely on this phone. " +
                    "The network is only used to download models you pick.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    detail: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(valueText, style = MaterialTheme.typography.labelLarge)
        Text(label, style = MaterialTheme.typography.bodySmall)
        Slider(
            value = current.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
