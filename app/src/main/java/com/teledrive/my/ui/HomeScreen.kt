package com.teledrive.my.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.teledrive.my.data.TeleFile
import com.teledrive.my.data.TeleStatus
import com.teledrive.my.telegram.UploadJob

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val files by viewModel.filteredFiles.collectAsState()
    val allFiles by viewModel.files.collectAsState()
    val jobs by viewModel.jobs.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val message by viewModel.message.collectAsState()
    val settings by viewModel.settings.collectAsState()

    var selected by remember { mutableStateOf<TeleFile?>(null) }
    var confirmDelete by remember { mutableStateOf<TeleFile?>(null) }

    val totalSize = remember(allFiles) { allFiles.sumOf { it.fileSize } }
    val visibleJobs = jobs.filter { it.isActive || it.status == com.teledrive.my.telegram.UploadStatus.FAILED }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.enqueueUris(uris)
    }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
                Text("MyTeleDrive", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                val channelLine = buildString {
                    append("${allFiles.size} files")
                    if (allFiles.isNotEmpty()) append("  •  ${formatFileSize(totalSize)}")
                    if (settings.channelTitle.isNotBlank()) append("  •  ${settings.channelTitle}")
                }
                Text(
                    text = channelLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Search
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("Search files") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            )

            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.weight(1f)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { Spacer(Modifier.height(2.dp)) }

                    if (visibleJobs.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Uploads",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = viewModel::clearFinishedJobs) { Text("Clear finished") }
                            }
                        }
                        items(visibleJobs, key = { "job-" + it.id }) { job ->
                            UploadJobRow(
                                job = job,
                                onRetry = { viewModel.retryJob(job.id) },
                                onDismiss = { viewModel.dismissJob(job.id) }
                            )
                        }
                    }

                    if (allFiles.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 64.dp, start = 24.dp, end = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(64.dp)
                                )
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    "No files yet",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Tap + to upload your first file to your private Telegram channel.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(18.dp))
                                Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Upload a file")
                                }
                            }
                        }
                    } else if (files.isEmpty()) {
                        item {
                            Text(
                                text = "No files match \"$query\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 32.dp)
                            )
                        }
                    }

                    items(files, key = { "file-" + it.id }) { file ->
                        val dl = downloads[file.id]
                        TeleFileRow(
                            file = file,
                            downloadProgress = when {
                                dl == null -> null
                                dl.error != null -> null
                                else -> dl.progress
                            },
                            onClick = { selected = file }
                        )
                        dl?.error?.let { error ->
                            Text(
                                text = "Download failed: $error",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }

                    item { Spacer(Modifier.height(88.dp)) }
                }
            }
        }

        FloatingActionButton(
            onClick = { picker.launch(arrayOf("*/*")) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Upload files")
        }
    }

    // ------------------------------------------------------------ file sheet

    selected?.let { file ->
        // Follow the freshest copy from Room while the sheet is open.
        val current = allFiles.firstOrNull { it.id == file.id } ?: file
        val dlState = downloads[current.id]

        ModalBottomSheet(
            onDismissRequest = { selected = null },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FileKindBadge(kindOf(current), iconSize = 28)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = current.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${kindOf(current).label}  •  ${formatFileSize(current.fileSize)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                DetailLine("Uploaded", formatDate(current.uploadDate))
                DetailLine("Type", current.mimeType.ifBlank { "—" })
                DetailLine("Status", current.status)
                if (current.localPath != null) {
                    DetailLine(
                        "On this phone",
                        if (current.localPath.startsWith("content://")) "Saved in Downloads/MyTeleDrive" else current.localPath
                    )
                }

                if (dlState != null && dlState.error == null) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (dlState.progress >= 0f) "Downloading… ${(dlState.progress * 100).toInt()}%"
                        else "Downloading…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(18.dp))
                SheetAction(
                    icon = Icons.Filled.Download,
                    label = if (current.localPath == null) "Download to phone" else "Download again",
                    enabled = dlState == null
                ) {
                    viewModel.download(current)
                }
                SheetAction(
                    icon = Icons.Filled.Share,
                    label = if (current.localPath == null) "Download & share" else "Share"
                ) {
                    val intent = HomeViewModel.shareIntentFor(context, current)
                    if (intent != null) {
                        context.startActivity(Intent.createChooser(intent, "Share ${current.fileName}"))
                        selected = null
                    } else {
                        viewModel.download(current) {
                            val fresh = viewModel.files.value.firstOrNull { it.id == current.id }
                            val shareIntent = fresh?.let { HomeViewModel.shareIntentFor(context, it) }
                            if (shareIntent != null) {
                                context.startActivity(Intent.createChooser(shareIntent, "Share ${current.fileName}"))
                            }
                        }
                        selected = null
                    }
                }
                SheetAction(
                    icon = Icons.Filled.Delete,
                    label = "Delete from Telegram",
                    destructive = true
                ) {
                    confirmDelete = current
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    confirmDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete file?") },
            text = {
                Text("\"${file.fileName}\" will be permanently deleted from your Telegram channel and from this device's list. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(file)
                        confirmDelete = null
                        selected = null
                        Toast.makeText(context, "Deleted", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetAction(
    icon: ImageVector,
    label: String,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
