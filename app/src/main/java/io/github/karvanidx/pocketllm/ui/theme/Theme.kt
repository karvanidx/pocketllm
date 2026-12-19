package io.github.karvanidx.pocketllm.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F6F5C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA6F2DA),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF4B635B),
    secondaryContainer = Color(0xFFCDE8DD),
    onSecondaryContainer = Color(0xFF072019),
    tertiary = Color(0xFF40606F),
    surface = Color(0xFFFBFDFA),
    surfaceVariant = Color(0xFFDBE5DE),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AD6BF),
    onPrimary = Color(0xFF003829),
    primaryContainer = Color(0xFF005141),
    onPrimaryContainer = Color(0xFFA6F2DA),
    secondary = Color(0xFFB2CCC1),
    secondaryContainer = Color(0xFF344B44),
    onSecondaryContainer = Color(0xFFCDE8DD),
    tertiary = Color(0xFFA7C9DA),
    surface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFF3F4944),
)

@Composable
fun PocketLlmTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}
