package com.teledrive.my.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teledrive.my.ui.theme.TgBackground
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgTextPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import com.teledrive.my.ui.theme.TgWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_PREVIEW_BYTES = 1024 * 1024 * 2L // 2 MB

/**
 * Built-in viewer for TXT, Markdown, JSON, CSV, XML, HTML, logs, and source code files.
 */
@Composable
fun TextViewerView(
    file: File,
    modifier: Modifier = Modifier
) {
    var content by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var truncated by remember(file.absolutePath) { mutableStateOf(false) }
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            runCatching {
                val len = file.length()
                if (len > MAX_PREVIEW_BYTES) {
                    truncated = true
                    file.inputStream().use { ins ->
                        val buf = ByteArray(MAX_PREVIEW_BYTES.toInt())
                        val read = ins.read(buf)
                        content = if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
                    }
                } else {
                    content = file.readText(Charsets.UTF_8)
                }
            }.onFailure { e ->
                errorMsg = e.message ?: "Unable to read text file"
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TgBackground)
    ) {
        when {
            errorMsg != null -> {
                Text(
                    text = errorMsg ?: "Error",
                    color = TgTextSecondary,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }
            content == null -> {
                CircularProgressIndicator(
                    color = TgPrimary,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    if (truncated) {
                        Text(
                            text = "Showing first 2 MB. Tap \"Open with\" to view the full file.",
                            color = TgWarning,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                    SelectionContainer {
                        Text(
                            text = content.orEmpty(),
                            color = TgTextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }
    }
}
