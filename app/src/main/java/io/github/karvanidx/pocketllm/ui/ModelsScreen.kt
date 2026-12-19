package io.github.karvanidx.pocketllm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.karvanidx.pocketllm.AppViewModel
import io.github.karvanidx.pocketllm.DownloadState
import io.github.karvanidx.pocketllm.data.DeviceProfile
import io.github.karvanidx.pocketllm.data.ModelCatalog
import io.github.karvanidx.pocketllm.data.ModelRecommender
import io.github.karvanidx.pocketllm.data.ModelSpec
import io.github.karvanidx.pocketllm.data.Recommendation
import io.github.karvanidx.pocketllm.data.Verdict
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(viewModel: AppViewModel) {
    val installed by viewModel.installed.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val profile = viewModel.deviceProfile
    val recommendations = remember(profile, settings.contextSize) {
        ModelRecommender.recommend(ModelCatalog.models, profile, settings.contextSize)
    }
    val installedFiles = installed

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Models") })
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        ) {
            item { DeviceCard(profile) }
            item { SectionTitle("For this phone") }
            items(recommendations, key = { it.spec.id }) { recommendation ->
                ModelCard(
                    recommendation = recommendation,
                    installed = installedFiles.any { it.name.equals(recommendation.spec.fileName, true) },
                    active = viewModel.activeModelName == recommendation.spec.fileName,
                    download = downloads[recommendation.spec.id],
                    onDownload = { viewModel.download(recommendation.spec) },
                    onCancel = { viewModel.cancelDownload(recommendation.spec) },
                    onSelect = {
                        installedFiles.firstOrNull {
                            it.name.equals(recommendation.spec.fileName, true)
                        }?.let { viewModel.loadModel(it) }
                    },
                )
            }

            if (installedFiles.isNotEmpty()) {
                item { SectionTitle("On this phone") }
                items(installedFiles, key = { it.absolutePath }) { file ->
                    InstalledRow(
                        file = file,
                        active = file.absolutePath == settings.modelPath,
                        known = ModelCatalog.byFileName(file.name),
                        onOpen = { viewModel.loadModel(file) },
                        onDelete = { viewModel.deleteModel(file) },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun DeviceCard(profile: DeviceProfile) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("This phone", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            Text(profile.summary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Model budget: ${formatBytes(profile.usableRamBytes)} of " +
                    "${formatBytes(profile.totalRamBytes)} RAM - recommended threads: ${profile.recommendedThreads}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun ModelCard(
    recommendation: Recommendation,
    installed: Boolean,
    active: Boolean,
    download: DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
) {
    val spec = recommendation.spec
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(spec.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${spec.quant} - ${spec.sizeMb} MB - ${spec.license}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VerdictChip(recommendation.verdict)
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = recommendation.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = spec.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(10.dp))

            when {
                active -> Text(
                    text = "Loaded and ready",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )

                installed -> Button(onClick = onSelect, modifier = Modifier.fillMaxWidth()) {
                    Text("Load")
                }

                download != null && download.error != null -> Column {
                    Text(
                        text = download.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                        Text("Retry")
                    }
                }

                download != null -> Column {
                    val label = if (download.total > 0) {
                        "${formatBytes(download.received)} / ${formatBytes(download.total)}"
                    } else {
                        formatBytes(download.received)
                    }
                    LinearProgressIndicator(
                        progress = { download.fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                }

                else -> Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                    Text("Download ${spec.sizeMb} MB")
                }
            }
        }
    }
}

@Composable
private fun InstalledRow(
    file: File,
    active: Boolean,
    known: ModelSpec?,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = known?.displayName ?: file.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    text = buildString {
                        append(formatBytes(file.length()))
                        if (known != null) append(" - ${known.quant}")
                        if (active) append(" - loaded")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!active) {
                TextButton(onClick = onOpen) { Text("Load") }
            }
            TextButton(onClick = onDelete) { Text("Delete") }
        }
    }
}

@Composable
private fun VerdictChip(verdict: Verdict) {
    val (label, container, content) = when (verdict) {
        Verdict.RECOMMENDED -> Triple(
            "Recommended",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        Verdict.USABLE -> Triple(
            "Usable",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Verdict.TOO_HEAVY -> Triple(
            "Too heavy",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

internal fun formatBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.0f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
