package io.github.karvanidx.pocketllm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import io.github.karvanidx.pocketllm.AppViewModel
import io.github.karvanidx.pocketllm.ChatMessage
import io.github.karvanidx.pocketllm.Role

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: AppViewModel) {
    val messages by viewModel.messages.collectAsState()
    val streaming by viewModel.streamingText.collectAsState()
    // The model name comes straight from settings so this screen recomposes with it.
    val settings by viewModel.settings.collectAsState()
    val modelName = settings.modelPath?.substringAfterLast('/')
    val engineState by viewModel.engineState.collectAsState()

    var draft by remember { mutableStateOf("") }

    val generating = engineState is InferenceEngine.State.Generating ||
        engineState is InferenceEngine.State.ProcessingUserPrompt
    val modelReady = engineState is InferenceEngine.State.ModelReady

    val listState = rememberLazyListState()
    val itemCount = messages.size + if (streaming.isNotEmpty() || generating) 1 else 0

    LaunchedEffect(itemCount, streaming.length) {
        if (itemCount > 0) listState.animateScrollToItem(itemCount - 1)
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = modelName ?: "No model loaded",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                    Text(
                        text = engineState.describe(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            },
            actions = {
                if (messages.isNotEmpty()) {
                    IconButton(onClick = { viewModel.clearChat() }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Clear chat")
                    }
                }
            },
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty() && streaming.isEmpty() && !generating) {
                EmptyChatPlaceholder(modelReady)
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                ) {
                    item { Spacer(Modifier.height(8.dp)) }
                    items(messages, key = { it.id }) { message ->
                        MessageBubble(message)
                    }
                    if (streaming.isNotEmpty() || generating) {
                        item(key = "streaming") {
                            AssistantBubble(
                                text = streaming.ifEmpty { "..." },
                                streaming = generating,
                            )
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }

        Surface(tonalElevation = 3.dp) {
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(if (modelReady) "Message" else "Load a model first") },
                    enabled = modelReady && !generating,
                    maxLines = 5,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(8.dp))
                if (generating) {
                    TextButton(onClick = { viewModel.stopGeneration() }) {
                        Text("Stop")
                    }
                } else {
                    Button(
                        onClick = {
                            val text = draft
                            draft = ""
                            viewModel.sendMessage(text)
                        },
                        enabled = modelReady && draft.isNotBlank(),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.height(56.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyChatPlaceholder(modelReady: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(32.dp),
    ) {
        Icon(
            imageVector = if (modelReady) Icons.AutoMirrored.Filled.Send else Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (modelReady) {
                "Ask anything. Everything stays on this phone."
            } else {
                "No model yet. Open the Models tab and download the one recommended for this phone."
            },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    if (message.role == Role.USER) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    } else {
        AssistantBubble(text = message.text, streaming = false)
    }
}

@Composable
private fun AssistantBubble(text: String, streaming: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (streaming) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.padding(start = 8.dp).size(12.dp),
                    )
                }
            }
        }
    }
}

private fun InferenceEngine.State.describe(): String = when (this) {
    is InferenceEngine.State.Uninitialized -> "engine starting"
    is InferenceEngine.State.Initializing -> "engine starting"
    is InferenceEngine.State.Initialized -> "engine ready, no model"
    is InferenceEngine.State.LoadingModel -> "loading model"
    is InferenceEngine.State.UnloadingModel -> "unloading"
    is InferenceEngine.State.ModelReady -> "ready"
    is InferenceEngine.State.Benchmarking -> "benchmarking"
    is InferenceEngine.State.ProcessingSystemPrompt -> "applying system prompt"
    is InferenceEngine.State.ProcessingUserPrompt -> "reading prompt"
    is InferenceEngine.State.Generating -> "generating"
    is InferenceEngine.State.Error -> "error: ${exception.message ?: "unknown"}"
}
