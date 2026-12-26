package com.teledrive.my.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import java.io.File
import kotlin.math.abs

/**
 * Google-Photos-grade fullscreen swipeable & zoomable image pager.
 * - Single-finger horizontal drag when unzoomed is NEVER consumed, so HorizontalPager
 *   slides smoothly between photos like a traditional gallery app.
 * - beyondViewportPageCount = 2 pre-loads & decodes adjacent photos in RAM for instant slides.
 * - Instant thumbnail-first display prevents black flashes while full-res downloads.
 * - Double-tap zooms at the exact tap point; single-tap toggles fullscreen chrome.
 */
@Composable
fun ImageGalleryPager(
    images: List<TeleFile>,
    initialIndex: Int,
    photoThumbPaths: Map<Long, String>,
    onResolveFile: suspend (TeleFile, (Int) -> Unit) -> Result<File>,
    onPrefetchNeighbor: (TeleFile) -> Unit,
    onActiveImageChanged: (TeleFile) -> Unit,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeIndex = initialIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeIndex) { images.size }
    var isCurrentZoomed by remember { mutableStateOf(false) }

    // Pre-fetch 2 previous + 2 next photos immediately on page change
    LaunchedEffect(pagerState.currentPage, images) {
        val cur = pagerState.currentPage
        images.getOrNull(cur)?.let {
            isCurrentZoomed = false
            onActiveImageChanged(it)
        }
        val neighbors = listOf(cur + 1, cur - 1, cur + 2, cur - 2)
        for (idx in neighbors) {
            images.getOrNull(idx)?.let { onPrefetchNeighbor(it) }
        }
    }

    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 2,
        userScrollEnabled = !isCurrentZoomed,
        pageSpacing = 12.dp,
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) { page ->
        val item = images[page]
        val thumbPath = photoThumbPaths[item.id]
        ZoomableImagePage(
            teleFile = item,
            thumbPath = thumbPath,
            onResolveFile = onResolveFile,
            onZoomChanged = { zoomed ->
                if (page == pagerState.currentPage) {
                    isCurrentZoomed = zoomed
                }
            },
            onSingleTap = onSingleTap
        )
    }
}

@Composable
private fun ZoomableImagePage(
    teleFile: TeleFile,
    thumbPath: String?,
    onResolveFile: suspend (TeleFile, (Int) -> Unit) -> Result<File>,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current

    var localFile by remember(teleFile.id, teleFile.localPath) {
        val existing = teleFile.localPath?.takeIf {
            it.isNotBlank() && File(it).exists() && !teleFile.isEncrypted
        }
        mutableStateOf(existing?.let { File(it) })
    }
    var progress by remember(teleFile.id) { mutableIntStateOf(0) }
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
        onZoomChanged(scale > 1.03f)
    }

    val previewModel = remember(localFile, thumbPath) {
        localFile ?: thumbPath?.takeIf { File(it).exists() }?.let { File(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(teleFile.id) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.08f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val targetScale = 2.6f
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val maxX = (size.width * (targetScale - 1f)) / 2f
                            val maxY = (size.height * (targetScale - 1f)) / 2f
                            scale = targetScale
                            offset = Offset(
                                x = ((cx - tapOffset.x) * (targetScale - 1f)).coerceIn(-maxX, maxX),
                                y = ((cy - tapOffset.y) * (targetScale - 1f)).coerceIn(-maxY, maxY)
                            )
                        }
                    }
                )
            }
            .pointerInput(teleFile.id) {
                // Gallery-grade gesture handler: NEVER steals single-finger swipes when scale == 1f!
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        val isPinching = pointerCount >= 2 || abs(zoomChange - 1f) > 0.01f
                        val isAlreadyZoomed = scale > 1.03f

                        if (isPinching || isAlreadyZoomed) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            val maxX = (size.width * (newScale - 1f)) / 2f
                            val maxY = (size.height * (newScale - 1f)) / 2f
                            val nextX = (offset.x + panChange.x).coerceIn(-maxX, maxX)
                            val nextY = (offset.y + panChange.y).coerceIn(-maxY, maxY)

                            val hitHorizontalEdge = isAlreadyZoomed && !isPinching &&
                                ((offset.x >= maxX - 1f && panChange.x > 0f) ||
                                    (offset.x <= -maxX + 1f && panChange.x < 0f))

                            scale = newScale
                            offset = if (newScale > 1.03f) Offset(nextX, nextY) else Offset.Zero

                            // Only consume when actually zooming or panning inside bounds;
                            // at the edge let HorizontalPager swipe smoothly to the next pic!
                            if (!hitHorizontalEdge) {
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            previewModel != null -> {
                val request = remember(previewModel) {
                    ImageRequest.Builder(context)
                        .data(previewModel)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .crossfade(false) // instant swap from thumbnail -> full-res with zero blink
                        .build()
                }
                AsyncImage(
                    model = request,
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
                // Subtle loading bar at bottom if we're still displaying thumbnail while full-res downloads
                if (localFile == null && progress in 0..99) {
                    LinearProgressIndicator(
                        progress = { (progress / 100f).coerceIn(0f, 1f) },
                        color = TgPrimary,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.5.dp)
                    )
                }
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
                            modifier = Modifier.size(44.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            color = TgPrimary,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    Text(
                        text = if (progress > 0) "Loading... $progress%" else "Loading photo...",
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
            }
        }
    }
}
