package com.omnipost.app.ui.theme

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

private val Violet = Color(0xFF6D5BFF)
private val VioletDark = Color(0xFFB9AEFF)

private val LightColors = lightColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    secondary = Color(0xFF00B39F),
    background = Color(0xFFF7F7FB),
    surface = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = VioletDark,
    onPrimary = Color(0xFF1B1340),
    secondary = Color(0xFF4FD8C6),
    background = Color(0xFF101014),
    surface = Color(0xFF1A1A20),
)

/** Per-platform accents. Used by the dashboard cards and target chips. */
object PlatformColors {
    val YouTube = Color(0xFFFF0033)
    val TikTok = Color(0xFF00F2EA)
    val Instagram = Color(0xFFE1306C)
    val Unknown = Color(0xFF9E9E9E)
}

@Composable
fun OmnipostTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Material You on Android 12+. Falls back to the brand palette below that.
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colors, content = content)
}
