package com.teledrive.my.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.teledrive.my.data.FileStatus
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.components.FileItem
import com.teledrive.my.ui.components.UploadProgressCard
import com.teledrive.my.ui.theme.TgBackground
import com.teledrive.my.ui.theme.TgDivider
import com.teledrive.my.ui.theme.TgError
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgSurface
import com.teledrive.my.ui.theme.TgSurfaceVariant
import com.teledrive.my.ui.theme.TgTextPrimary
import com.teledrive.my.ui.theme.TgTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = viewModel()
) {
    val context = LocalContext.current
    val files by viewModel.files.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val totalSize by viewModel.totalSize.collectAsState()
    val fileCount by viewModel.fileCount.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val activeUpload by viewModel.activeUpload.collectAsState()
    val activeDownload by viewModel.activeDownload.collectAsState()
    val connectionLabel by viewModel.connectionLabel.collectAsState()

    var selectedFile by remember { mutableStateOf<TeleFile?>(null) }
    var fileToDelete by remember { mutableStateOf<TeleFile?>(null) }
    var fileForDetails by remember { mutableStateOf<TeleFile?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.enqueueUploads(uris)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.shareIntent.collect { intent ->
            runCatching { context.startActivity(intent) }
        }
    }

    Scaffold(
        containerColor = TgBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TgSurface,
                    titleContentColor = TgTextPrimary
                ),
                title = {
                    Column {
                        Text(
                            text = "MyTeleDrive",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "$fileCount files  •  ${FileUtils.formatSize(totalSize)}  •  $connectionLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = TgTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::syncChannelHistory) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Sync from Telegram",
                            tint = TgTextPrimary
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = TgTextPrimary
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { filePicker.launch(arrayOf("*/*")) },
                containerColor = TgPrimary,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Upload files"
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Search bar
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("Search files...", color = TgTextSecondary) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = TgTextSecondary
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = TgTextSecondary
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TgSurfaceVariant,
                    unfocusedContainerColor = TgSurfaceVariant,
                    focusedBorderColor = TgPrimary,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = TgTextPrimary,
                    unfocusedTextColor = TgTextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Active upload / download progress cards
            activeUpload?.let { UploadProgressCard(transfer = it) }
            activeDownload?.let { UploadProgressCard(transfer = it) }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = viewModel::syncChannelHistory,
                modifier = Modifier.fillMaxSize()
            ) {
                if (files.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = TgTextSecondary.copy(alpha = 0.6f),
                                modifier = Modifier.size(64.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = if (query.isBlank()) {
                                    "No files yet. Tap + to upload"
                                } else {
                                    "No files match \"$query\""
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = TgTextSecondary
                            )
                            if (query.isBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Or share any file from Gallery, WhatsApp, or Files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TgTextSecondary.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(files, key = { it.id }) { file ->
                            FileItem(
                                file = file,
                                onClick = { selectedFile = file }
                            )
                            HorizontalDivider(
                                color = TgDivider,
                                modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Bottom sheet for file actions
    selectedFile?.let { file ->
        ModalBottomSheet(
            onDismissRequest = { selectedFile = null },
            sheetState = rememberModalBottomSheetState(),
            containerColor = TgSurface
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = file.fileName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TgTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                Text(
                    text = "${FileUtils.formatSize(file.fileSize)}  •  ${FileUtils.formatDate(file.uploadDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TgTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = TgDivider)

                if (file.status == FileStatus.FAILED) {
                    SheetActionItem(
                        icon = Icons.Rounded.Refresh,
                        label = "Retry Upload",
                        tint = TgPrimary
                    ) {
                        selectedFile = null
                        viewModel.retryUpload(file)
                    }
                }

                if (file.status == FileStatus.DONE) {
                    SheetActionItem(
                        icon = Icons.Rounded.Download,
                        label = "Download to Downloads/MyTeleDrive",
                        tint = TgPrimary
                    ) {
                        selectedFile = null
                        viewModel.downloadFile(file)
                    }
                    SheetActionItem(
                        icon = Icons.Rounded.Share,
                        label = "Share to other app",
                        tint = TgTextPrimary
                    ) {
                        selectedFile = null
                        viewModel.shareFile(file)
                    }
                }

                SheetActionItem(
                    icon = Icons.Rounded.Info,
                    label = "Details",
                    tint = TgTextPrimary
                ) {
                    selectedFile = null
                    fileForDetails = file
                }

                SheetActionItem(
                    icon = Icons.Rounded.Delete,
                    label = "Delete from Telegram",
                    tint = TgError
                ) {
                    selectedFile = null
                    fileToDelete = file
                }
            }
        }
    }

    // Delete confirmation dialog
    fileToDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            containerColor = TgSurface,
            title = { Text("Delete file?", color = TgTextPrimary) },
            text = {
                Text(
                    "\"${file.fileName}\" will be permanently deleted from your private Telegram channel and local list.",
                    color = TgTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = file
                    fileToDelete = null
                    viewModel.deleteFile(target)
                }) {
                    Text("Delete", color = TgError, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("Cancel", color = TgTextSecondary)
                }
            }
        )
    }

    // File details dialog
    fileForDetails?.let { file ->
        AlertDialog(
            onDismissRequest = { fileForDetails = null },
            containerColor = TgSurface,
            title = { Text("File Details", color = TgTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailRow("Name", file.fileName)
                    DetailRow("Size", FileUtils.formatSize(file.fileSize))
                    DetailRow("Type", file.mimeType)
                    DetailRow("Uploaded", FileUtils.formatDate(file.uploadDate))
                    DetailRow("Status", file.status)
                    DetailRow("Encrypted", if (file.isEncrypted) "Yes (AES-256-GCM)" else "No")
                    DetailRow("Telegram Msg ID", if (file.messageId > 0) file.messageId.toString() else "Pending")
                }
            },
            confirmButton = {
                TextButton(onClick = { fileForDetails = null }) {
                    Text("Close", color = TgPrimary)
                }
            }
        )
    }
}

@Composable
private fun SheetActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(label, color = tint) },
        leadingContent = { Icon(icon, contentDescription = null, tint = tint) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TgTextSecondary
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = TgTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
