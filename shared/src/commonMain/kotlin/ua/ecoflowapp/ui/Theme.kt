package ua.ecoflowapp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal val Green = Color(0xFF20D995)
internal val Amber = Color(0xFFFFB547)
internal val Red = Color(0xFFFF5D68)

private val LightColors = lightColorScheme(
    primary = Color(0xFF008D67),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB8F4DF),
    onPrimaryContainer = Color(0xFF002116),
    secondary = Color(0xFF52645D),
    background = Color(0xFFF3F6F5),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE4EBE8),
    error = Red,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF20D995),
    onPrimary = Color(0xFF002116),
    primaryContainer = Color(0xFF07543E),
    onPrimaryContainer = Color(0xFFB8F4DF),
    secondary = Color(0xFFB4CCC2),
    background = Color(0xFF0B100F),
    surface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFF27312D),
    onBackground = Color(0xFFF2F6F4),
    onSurface = Color(0xFFF2F6F4),
    onSurfaceVariant = Color(0xFF9AA7A2),
    error = Color(0xFFFF8A80),
)

@Composable
fun StationTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
