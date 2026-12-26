package com.teledrive.my.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.teledrive.my.data.FileCategory
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.components.categoryVisuals
import com.teledrive.my.ui.theme.TgBackground
import com.teledrive.my.ui.theme.TgError
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgSurface
import com.teledrive.my.ui.theme.TgTextPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import java.io.File

/**
 * Unified all-rounder file viewer overlay.
 * Opens photos (zoomable swipe gallery), videos (ExoPlayer), audio (ExoPlayer),
 * PDFs (PdfRenderer), and text/code files natively inside the app, and launches
 * external apps via FileProvider for any other format (DOCX, XLSX, ZIP, APK, etc.).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileViewerScreen(
    file: TeleFile,
    galleryImages: List<TeleFile>,
    photoThumbPaths: Map<Long, String>,
    onResolveFile: suspend (TeleFile, (Int) -> Unit) -> Result<File>,
    onPrefetchNeighbor: (TeleFile) -> Unit,
    onDownload: (TeleFile) -> Unit,
    onShare: (TeleFile) -> Unit,
    onOpenExternal: (TeleFile) -> Unit,
    onDelete: (TeleFile) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    var activeFile by remember(file.id) { mutableStateOf(file) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }

    val isPhoto = FileUtils.categorize(file.fileName, file.mimeType) == FileCategory.PHOTO &&
        galleryImages.isNotEmpty()
    val category = FileUtils.categorize(activeFile.fileName, activeFile.mimeType)
    val isText = category != FileCategory.PHOTO &&
        category != FileCategory.VIDEO &&
        category != FileCategory.AUDIO &&
        category != FileCategory.PDF &&
        FileUtils.isTextLikeFile(activeFile.fileName, activeFile.mimeType)

    var resolvedFile by remember(file.id) { mutableStateOf<File?>(null) }
    var downloadProgress by remember(file.id) { mutableIntStateOf(0) }
    var loadError by remember(file.id) { mutableStateOf<String?>(null) }

    // Non-photo items resolve once here so Video/Audio/PDF/Text/External open smoothly
    LaunchedEffect(file.id, isPhoto) {
        if (!isPhoto) {
            loadError = null
            val res = onResolveFile(file) { pct -> downloadProgress = pct }
            res.onSuccess { f -> resolvedFile = f }
                .onFailure { e -> loadError = e.message ?: "Failed to load file" }
        }
    }

    val topBg = if (isPhoto || category == FileCategory.VIDEO) {
        Color.Black.copy(alpha = 0.85f)
    } else {
        TgSurface
    }

    Scaffold(
        containerColor = if (isPhoto || category == FileCategory.VIDEO) Color.Black else TgBackground,
        topBar = {
            AnimatedVisibility(
                visible = !isPhoto || showChrome,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = topBg,
                        titleContentColor = Color.White
                    ),
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = activeFile.fileName.removeSuffix(".enc"),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = if (isPhoto) {
                                val idx = galleryImages.indexOfFirst { it.id == activeFile.id }.coerceAtLeast(0) + 1
                                "$idx / ${galleryImages.size}  •  ${FileUtils.formatSize(activeFile.fileSize)}"
                            } else {
                                FileUtils.formatSize(activeFile.fileSize)
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { onOpenExternal(activeFile) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open with external app",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = { onDownload(activeFile) }) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = { onShare(activeFile) }) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete",
                                tint = TgError
                            )
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isPhoto) androidx.compose.foundation.layout.PaddingValues(0.dp) else innerPadding)
        ) {
            if (isPhoto) {
                val startIdx = galleryImages.indexOfFirst { it.id == file.id }.coerceAtLeast(0)
                ImageGalleryPager(
                    images = galleryImages,
                    initialIndex = startIdx,
                    photoThumbPaths = photoThumbPaths,
                    onResolveFile = onResolveFile,
                    onPrefetchNeighbor = onPrefetchNeighbor,
                    onActiveImageChanged = { activeFile = it },
                    onSingleTap = { showChrome = !showChrome }
                )
            } else {
                when {
                    loadError != null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = loadError ?: "Failed to open file",
                                color = TgTextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { onOpenExternal(activeFile) },
                                colors = ButtonDefaults.buttonColors(containerColor = TgPrimary)
                            ) {
                                Text("Try Open With...")
                            }
                        }
                    }
                    resolvedFile == null -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (downloadProgress in 1..99) {
                                CircularProgressIndicator(
                                    progress = { downloadProgress / 100f },
                                    color = TgPrimary,
                                    modifier = Modifier.size(52.dp)
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = TgPrimary,
                                    modifier = Modifier.size(52.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = if (downloadProgress > 0) {
                                    "Downloading from Telegram... $downloadProgress%"
                                } else {
                                    "Preparing file..."
                                },
                                color = TgTextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    else -> {
                        val local = resolvedFile!!
                        when {
                            category == FileCategory.VIDEO -> VideoPlayerView(file = local)
                            category == FileCategory.AUDIO -> AudioPlayerView(
                                file = local,
                                title = activeFile.fileName.removeSuffix(".enc"),
                                fileSize = activeFile.fileSize
                            )
                            category == FileCategory.PDF -> PdfViewerView(file = local)
                            isText -> TextViewerView(file = local)
                            else -> ExternalFileCard(
                                file = activeFile,
                                onOpenExternal = { onOpenExternal(activeFile) },
                                onDownload = { onDownload(activeFile) },
                                onShare = { onShare(activeFile) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = TgSurface,
            title = { Text("Delete file?", color = TgTextPrimary) },
            text = {
                Text(
                    "\"${activeFile.fileName}\" will be permanently deleted from your private Telegram channel.",
                    color = TgTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = activeFile
                    showDeleteConfirm = false
                    onDelete(toDelete)
                    onClose()
                }) {
                    Text("Delete", color = TgError, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = TgTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ExternalFileCard(
    file: TeleFile,
    onOpenExternal: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit
) {
    val category = FileUtils.categorize(file.fileName, file.mimeType)
    val (icon, tint) = categoryVisuals(category)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(50.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = file.fileName.removeSuffix(".enc"),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TgTextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "${FileUtils.formatSize(file.fileSize)}  •  ${file.mimeType}",
            style = MaterialTheme.typography.bodySmall,
            color = TgTextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(26.dp))
        Button(
            onClick = onOpenExternal,
            colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                if (category == FileCategory.APK) "Install / Open APK" else "Open with App"
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        TextButton(onClick = onDownload) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = TgPrimary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Save to Downloads", color = TgPrimary)
        }
        TextButton(onClick = onShare) {
            Icon(Icons.Rounded.Share, contentDescription = null, tint = TgTextSecondary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Share", color = TgTextSecondary)
        }
    }
}
