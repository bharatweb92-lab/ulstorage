package com.teledrive.my.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Telegram dark blue-grey palette
val TgBackground = Color(0xFF0E1621)
val TgSurface = Color(0xFF17212B)
val TgSurfaceVariant = Color(0xFF242F3D)
val TgDivider = Color(0xFF1F2B38)
val TgPrimary = Color(0xFF2AABEE)
val TgPrimaryMuted = Color(0xFF5288C1)
val TgTextPrimary = Color(0xFFF5F7FA)
val TgTextSecondary = Color(0xFF8B9CAB)
val TgSuccess = Color(0xFF4CAF50)
val TgWarning = Color(0xFFFFB74D)
val TgError = Color(0xFFEF5350)

private val DarkColors = darkColorScheme(
    primary = TgPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A54),
    onPrimaryContainer = Color(0xFFBFE6FF),
    secondary = TgPrimaryMuted,
    onSecondary = Color.White,
    background = TgBackground,
    onBackground = TgTextPrimary,
    surface = TgSurface,
    onSurface = TgTextPrimary,
    surfaceVariant = TgSurfaceVariant,
    onSurfaceVariant = TgTextSecondary,
    outline = Color(0xFF2F3E4E),
    outlineVariant = TgDivider,
    error = TgError,
    onError = Color.White
)

@Composable
fun MyTeleDriveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
