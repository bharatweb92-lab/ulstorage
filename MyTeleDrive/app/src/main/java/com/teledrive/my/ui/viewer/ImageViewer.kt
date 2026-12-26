package com.teledrive.my.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import java.io.File

/**
 * Fullscreen zoomable image viewer with HorizontalPager swipe across gallery photos.
 * Supports pinch-to-zoom, pan, and double-tap to zoom in/out.
 */
@Composable
fun ImageGalleryPager(
    images: List<TeleFile>,
    initialIndex: Int,
    onResolveFile: suspend (TeleFile, (Int) -> Unit) -> Result<File>,
    onActiveImageChanged: (TeleFile) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeIndex = initialIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeIndex) { images.size }
    var isCurrentZoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage, images) {
        images.getOrNull(pagerState.currentPage)?.let {
            isCurrentZoomed = false
            onActiveImageChanged(it)
        }
    }

    HorizontalPager(
        state = pagerState,
        userScrollEnabled = !isCurrentZoomed,
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) { page ->
        val item = images[page]
        ZoomableImagePage(
            teleFile = item,
            onResolveFile = onResolveFile,
            onZoomChanged = { zoomed ->
                if (page == pagerState.currentPage) {
                    isCurrentZoomed = zoomed
                }
            }
        )
    }
}

@Composable
private fun ZoomableImagePage(
    teleFile: TeleFile,
    onResolveFile: suspend (TeleFile, (Int) -> Unit) -> Result<File>,
    onZoomChanged: (Boolean) -> Unit
) {
    var localFile by remember(teleFile.id, teleFile.localPath) {
        val existing = teleFile.localPath?.takeIf { it.isNotBlank() && File(it).exists() && !teleFile.isEncrypted }
        mutableStateOf(existing?.let { File(it) })
    }
    var progress by remember(teleFile.id) { mutableStateOf(0) }
    var errorMsg by remember(teleFile.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(teleFile.id) {
        if (localFile == null) {
            errorMsg = null
            val res = onResolveFile(teleFile) { pct -> progress = pct }
            res.onSuccess { f -> localFile = f }
                .onFailure { e -> errorMsg = e.message ?: "Could not load image" }
        }
    }

    var scale by remember(teleFile.id) { mutableFloatStateOf(1f) }
    var offset by remember(teleFile.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(teleFile.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.6f
                        }
                    }
                )
            }
            .pointerInput(teleFile.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    if (newScale > 1f) {
                        val maxX = (size.width * (newScale - 1f)) / 2f
                        val maxY = (size.height * (newScale - 1f)) / 2f
                        offset = Offset(
                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                    } else {
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            localFile != null -> {
                AsyncImage(
                    model = localFile,
                    contentDescription = teleFile.fileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
            errorMsg != null -> {
                Text(
                    text = errorMsg ?: "Failed to load image",
                    color = TgTextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(24.dp)
                )
            }
            else -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (progress in 1..99) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            color = TgPrimary,
                            modifier = Modifier.size(48.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            color = TgPrimary,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                    Text(
                        text = if (progress > 0) "Loading photo... $progress%" else "Loading photo...",
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
        }
    }
}
