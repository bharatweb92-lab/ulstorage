package com.teledrive.my.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Telegram-style dark palette. */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF2AABEE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1D4258),
    onPrimaryContainer = Color(0xFFD6F0FF),
    secondary = Color(0xFF7FC4EC),
    onSecondary = Color(0xFF0B2A3D),
    background = Color(0xFF0E1621),
    onBackground = Color(0xFFE8EEF4),
    surface = Color(0xFF17212B),
    onSurface = Color(0xFFE8EEF4),
    surfaceVariant = Color(0xFF242F3D),
    onSurfaceVariant = Color(0xFF8FA3B8),
    outline = Color(0xFF2F3D4E),
    error = Color(0xFFE57373),
    onError = Color.White,
    errorContainer = Color(0xFF4A2528),
    onErrorContainer = Color(0xFFF3C1C1)
)

@Composable
fun MyTeleDriveTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
