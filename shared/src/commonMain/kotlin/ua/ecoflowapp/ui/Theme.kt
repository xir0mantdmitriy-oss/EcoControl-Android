package ua.ecoflowapp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal val Green = Color(0xFF2E9E5B)
internal val Amber = Color(0xFFE39B1B)
internal val Red = Color(0xFFD64545)

private val LightColors = lightColorScheme(
    primary = Color(0xFF00897B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF4A6360),
    background = Color(0xFFF5F7F7),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE6ECEB),
    error = Red,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4DB6AC),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFFB1CCC8),
    background = Color(0xFF101414),
    surface = Color(0xFF181D1D),
    surfaceVariant = Color(0xFF263030),
    error = Color(0xFFFF8A80),
)

@Composable
fun StationTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
