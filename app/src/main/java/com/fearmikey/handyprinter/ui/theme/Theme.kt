package com.fearmikey.handyprinter.ui.theme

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

private val Green = Color(0xFF1B8F5A)
private val GreenDark = Color(0xFF6FDBA4)

private val LightColors = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB8F2D2),
    onPrimaryContainer = Color(0xFF002112),
    secondary = Color(0xFF4E6356),
    tertiary = Color(0xFF3C6472),
    background = Color(0xFFF6F8F6),
    surface = Color(0xFFF6F8F6),
)

private val DarkColors = darkColorScheme(
    primary = GreenDark,
    onPrimary = Color(0xFF003920),
    primaryContainer = Color(0xFF005231),
    onPrimaryContainer = Color(0xFFB8F2D2),
    secondary = Color(0xFFB5CCBC),
    tertiary = Color(0xFFA4CDDD),
)

/** Status colors used across screens. */
object StatusColors {
    val ok = Color(0xFF2E9D5F)
    val warn = Color(0xFFE09B1A)
    val error = Color(0xFFD64545)
    val idle = Color(0xFF8A8F8C)
    val heating = Color(0xFFE5602B)
}

@Composable
fun HandyPrinterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
