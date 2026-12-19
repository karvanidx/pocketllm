package io.github.karvanidx.pocketllm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.karvanidx.pocketllm.ui.PocketLlmApp
import io.github.karvanidx.pocketllm.ui.theme.PocketLlmTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Root() }
    }

    @Composable
    private fun Root() {
        PocketLlmTheme {
            val viewModel: AppViewModel = viewModel()
            PocketLlmApp(viewModel)
        }
    }
}
