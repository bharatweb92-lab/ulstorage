package com.teledrive.my.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.teledrive.my.data.BulkDownloadCategory
import com.teledrive.my.data.FileCategory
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
import com.teledrive.my.ui.theme.TgWarning
import com.teledrive.my.ui.viewer.FileViewerScreen
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = viewModel()
) {
    val context = LocalContext.current
    val selectedTab by viewModel.selectedTab.collectAsState()
    val selectedFilter by viewModel.selectedFilter.collectAsState()
    val selectedFolder by viewModel.selectedFolder.collectAsState()
    val cloudFolders by viewModel.cloudFolders.collectAsState()
    val documentFiles by viewModel.documentFiles.collectAsState()
    val galleryPhotos by viewModel.galleryPhotos.collectAsState()
    val videoFiles by viewModel.videoFiles.collectAsState()
    val photoThumbPaths by viewModel.photoThumbPaths.collectAsState()
    val isBackupPaused by viewModel.isBackupPaused.collectAsState()
    val backupQueueCount by viewModel.backupQueueCount.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val totalSize by viewModel.totalSize.collectAsState()
    val fileCount by viewModel.fileCount.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val activeUpload by viewModel.activeUpload.collectAsState()
    val activeDownload by viewModel.activeDownload.collectAsState()
    val bulkDownload by viewModel.bulkDownload.collectAsState()
    val allFiles by viewModel.allDoneFiles.collectAsState()
    val connectionLabel by viewModel.connectionLabel.collectAsState()

    var showBulkDownloadDialog by remember { mutableStateOf(false) }

    var viewerFile by remember { mutableStateOf<TeleFile?>(null) }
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
        viewModel.externalIntent.collect { intent ->
            runCatching { context.startActivity(intent) }
                .onFailure {
                    snackbarHostState.showSnackbar("No installed app can open this file type")
                }
        }
    }

    // Fullscreen built-in All-Rounder File Viewer overlay
    val currentlyViewing = viewerFile
    if (currentlyViewing != null) {
        FileViewerScreen(
            file = currentlyViewing,
            galleryImages = galleryPhotos.filter { it.status == FileStatus.DONE },
            photoThumbPaths = photoThumbPaths,
            onResolveFile = viewModel::resolveFileForViewing,
            onPrefetchNeighbor = viewModel::prefetchNeighbor,
            onDownload = viewModel::downloadFile,
            onShare = viewModel::shareFile,
            onOpenExternal = viewModel::openWithExternalApp,
            onDelete = viewModel::deleteFile,
            onClose = { viewerFile = null }
        )
        return
    }

    LaunchedEffect(Unit) {
        viewModel.refreshBackupPausedState()
    }

    val filteredDocs = remember(documentFiles, selectedFilter, selectedFolder) {
        val byFolder = if (selectedFolder != null) {
            documentFiles.filter { it.folderName == selectedFolder }
        } else {
            documentFiles
        }
        when (selectedFilter) {
            FileFilterChip.ALL -> byFolder
            FileFilterChip.PDF -> byFolder.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.PDF }
            FileFilterChip.DOCS -> byFolder.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.DOCUMENT }
            FileFilterChip.AUDIO -> byFolder.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.AUDIO }
            FileFilterChip.ZIP -> byFolder.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.ZIP }
            FileFilterChip.APK -> byFolder.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.APK }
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
                            text = when (selectedTab) {
                                HomeTab.FILES -> "Adrive"
                                HomeTab.GALLERY -> "Gallery"
                                HomeTab.VIDEOS -> "Videos"
                            },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        val tabStats = when (selectedTab) {
                            HomeTab.FILES -> "${documentFiles.size} files  •  $fileCount total (${FileUtils.formatSize(totalSize)})"
                            HomeTab.GALLERY -> "${galleryPhotos.size} photos  •  $connectionLabel"
                            HomeTab.VIDEOS -> "${videoFiles.size} videos  •  $connectionLabel"
                        }
                        Text(
                            text = tabStats,
                            style = MaterialTheme.typography.labelSmall,
                            color = TgTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showBulkDownloadDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Download All",
                            tint = if (bulkDownload != null) TgPrimary else TgTextPrimary
                        )
                    }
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
        bottomBar = {
            NavigationBar(containerColor = TgSurface) {
                NavigationBarItem(
                    selected = selectedTab == HomeTab.FILES,
                    onClick = { viewModel.selectTab(HomeTab.FILES) },
                    icon = { Icon(Icons.Rounded.Folder, contentDescription = "Files") },
                    label = { Text("Files") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = TgPrimary,
                        selectedTextColor = TgPrimary,
                        indicatorColor = TgPrimary.copy(alpha = 0.16f),
                        unselectedIconColor = TgTextSecondary,
                        unselectedTextColor = TgTextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.GALLERY,
                    onClick = { viewModel.selectTab(HomeTab.GALLERY) },
                    icon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Gallery") },
                    label = { Text("Gallery") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = TgPrimary,
                        selectedTextColor = TgPrimary,
                        indicatorColor = TgPrimary.copy(alpha = 0.16f),
                        unselectedIconColor = TgTextSecondary,
                        unselectedTextColor = TgTextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.VIDEOS,
                    onClick = { viewModel.selectTab(HomeTab.VIDEOS) },
                    icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = "Videos") },
                    label = { Text("Videos") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = TgPrimary,
                        selectedTextColor = TgPrimary,
                        indicatorColor = TgPrimary.copy(alpha = 0.16f),
                        unselectedIconColor = TgTextSecondary,
                        unselectedTextColor = TgTextSecondary
                    )
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    val mimeFilter = when (selectedTab) {
                        HomeTab.GALLERY -> arrayOf("image/*")
                        HomeTab.VIDEOS -> arrayOf("video/*")
                        HomeTab.FILES -> arrayOf("*/*")
                    }
                    filePicker.launch(mimeFilter)
                },
                containerColor = TgPrimary,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Upload"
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
                placeholder = {
                    Text(
                        when (selectedTab) {
                            HomeTab.FILES -> "Search files..."
                            HomeTab.GALLERY -> "Search photos..."
                            HomeTab.VIDEOS -> "Search videos..."
                        },
                        color = TgTextSecondary
                    )
                },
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

            // ONE-TAP Download All for the current tab (Adrive v2.1.0)
            val tabBulkCategory = when (selectedTab) {
                HomeTab.FILES -> BulkDownloadCategory.ALL
                HomeTab.GALLERY -> BulkDownloadCategory.PHOTOS
                HomeTab.VIDEOS -> BulkDownloadCategory.VIDEOS
            }
            val tabBulkCount = remember(allFiles, tabBulkCategory) {
                allFiles.count { file ->
                    file.status == FileStatus.DONE &&
                        tabBulkCategory.matches(FileUtils.categorize(file.fileName, file.mimeType))
                }
            }
            if (bulkDownload == null && tabBulkCount > 0) {
                Button(
                    onClick = { viewModel.startBulkDownload(tabBulkCategory) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TgPrimary,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Download All ${tabBulkCategory.label} ($tabBulkCount)",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            // Filter chips + cloud-restored folder chips for Files tab
            if (selectedTab == HomeTab.FILES) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FileFilterChip.entries.forEach { chip ->
                        FilterChip(
                            selected = selectedFilter == chip && selectedFolder == null,
                            onClick = { viewModel.selectFilter(chip) },
                            label = { Text(chip.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TgPrimary.copy(alpha = 0.22f),
                                selectedLabelColor = TgPrimary,
                                containerColor = TgSurfaceVariant,
                                labelColor = TgTextSecondary
                            )
                        )
                    }
                    cloudFolders.forEach { folder ->
                        FilterChip(
                            selected = selectedFolder == folder,
                            onClick = {
                                viewModel.selectFolder(if (selectedFolder == folder) null else folder)
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(folder.substringAfterLast('/')) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TgPrimary.copy(alpha = 0.22f),
                                selectedLabelColor = TgPrimary,
                                containerColor = TgSurfaceVariant,
                                labelColor = TgTextSecondary
                            )
                        )
                    }
                }
            }

            // Full-Phone Backup health banner when running or paused
            if (backupQueueCount > 0 || isBackupPaused) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isBackupPaused) TgWarning.copy(alpha = 0.14f) else TgPrimary.copy(alpha = 0.14f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isBackupPaused) Icons.Rounded.Pause else Icons.Rounded.CloudSync,
                            contentDescription = null,
                            tint = if (isBackupPaused) TgWarning else TgPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isBackupPaused) {
                                "Full-Phone Backup paused"
                            } else {
                                "Backing up $backupQueueCount file(s)..."
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = TgTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::toggleBackupPaused) {
                            Text(
                                text = if (isBackupPaused) "Resume" else "Pause",
                                color = if (isBackupPaused) TgWarning else TgPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Active upload / download progress cards
            activeUpload?.let { UploadProgressCard(transfer = it) }
            activeDownload?.let { UploadProgressCard(transfer = it) }
            bulkDownload?.let {
                UploadProgressCard(
                    transfer = it,
                    onCancel = viewModel::cancelBulkDownload
                )
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = viewModel::syncChannelHistory,
                modifier = Modifier.fillMaxSize()
            ) {
                when (selectedTab) {
                    HomeTab.FILES -> {
                        if (filteredDocs.isEmpty()) {
                            EmptyState(
                                message = if (query.isBlank()) {
                                    "No files yet. Tap + to upload"
                                } else {
                                    "No files match \"$query\""
                                },
                                subtitle = "PDFs, Docs, Audio, ZIPs, APKs & more stay organized here."
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 88.dp)
                            ) {
                                items(filteredDocs, key = { it.id }) { file ->
                                    FileItem(
                                        file = file,
                                        onClick = {
                                            if (file.status == FileStatus.DONE) {
                                                viewerFile = file
                                            } else {
                                                selectedFile = file
                                            }
                                        },
                                        onMoreClick = { selectedFile = file }
                                    )
                                    HorizontalDivider(
                                        color = TgDivider,
                                        modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                                    )
                                }
                            }
                        }
                    }

                    HomeTab.GALLERY -> {
                        if (galleryPhotos.isEmpty()) {
                            EmptyState(
                                message = if (query.isBlank()) {
                                    "No photos yet. Tap + to upload"
                                } else {
                                    "No photos match \"$query\""
                                },
                                subtitle = "Your uploaded images appear here in a clean gallery grid."
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                contentPadding = PaddingValues(
                                    start = 4.dp,
                                    end = 4.dp,
                                    top = 4.dp,
                                    bottom = 88.dp
                                ),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(galleryPhotos, key = { it.id }) { photo ->
                                    GalleryPhotoTile(
                                        photo = photo,
                                        thumbPath = photoThumbPaths[photo.id],
                                        onVisible = { viewModel.prefetchPhoto(photo) },
                                        onClick = {
                                            if (photo.status == FileStatus.DONE) {
                                                viewerFile = photo
                                            } else {
                                                selectedFile = photo
                                            }
                                        },
                                        onLongClick = { selectedFile = photo }
                                    )
                                }
                            }
                        }
                    }

                    HomeTab.VIDEOS -> {
                        if (videoFiles.isEmpty()) {
                            EmptyState(
                                message = if (query.isBlank()) {
                                    "No videos yet. Tap + to upload"
                                } else {
                                    "No videos match \"$query\""
                                },
                                subtitle = "Tap any video to stream and play right inside MyTeleDrive."
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 6.dp,
                                    bottom = 88.dp
                                ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(videoFiles, key = { it.id }) { video ->
                                    VideoTile(
                                        video = video,
                                        thumbPath = photoThumbPaths[video.id],
                                        onVisible = { viewModel.prefetchPhoto(video) },
                                        onClick = {
                                            if (video.status == FileStatus.DONE) {
                                                viewerFile = video
                                            } else {
                                                selectedFile = video
                                            }
                                        },
                                        onMoreClick = { selectedFile = video }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // One-tap "Download All" category chooser (top-bar Download icon)
    if (showBulkDownloadDialog) {
        BulkDownloadDialog(
            doneFiles = allFiles.filter { it.status == FileStatus.DONE },
            initialCategory = when (selectedTab) {
                HomeTab.FILES -> BulkDownloadCategory.ALL
                HomeTab.GALLERY -> BulkDownloadCategory.PHOTOS
                HomeTab.VIDEOS -> BulkDownloadCategory.VIDEOS
            },
            isBulkRunning = bulkDownload != null,
            onDismiss = { showBulkDownloadDialog = false },
            onStart = { category ->
                showBulkDownloadDialog = false
                viewModel.startBulkDownload(category)
            }
        )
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
                        icon = Icons.Rounded.Visibility,
                        label = "Open in Adrive",
                        tint = TgPrimary
                    ) {
                        selectedFile = null
                        viewerFile = file
                    }
                    SheetActionItem(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = "Open with external app",
                        tint = TgTextPrimary
                    ) {
                        selectedFile = null
                        viewModel.openWithExternalApp(file)
                    }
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
                    if (file.folderName.isNotBlank()) DetailRow("Folder", file.folderName)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryPhotoTile(
    photo: TeleFile,
    thumbPath: String?,
    onVisible: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current

    LaunchedEffect(photo.id, photo.localPath) {
        onVisible()
    }

    // Prefer fast tiny thumbnail first for instant grid render, fallback to full cached photo
    val displayFile = remember(photo.localPath, thumbPath, photo.isEncrypted) {
        if (photo.isEncrypted) {
            null
        } else {
            val full = photo.localPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { File(it) }
            val thumb = thumbPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { File(it) }
            thumb ?: full
        }
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(TgSurfaceVariant)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (displayFile != null) {
            val request = remember(displayFile) {
                ImageRequest.Builder(context)
                    .data(displayFile)
                    .size(360) // Downsampled decode: 10x less RAM & silky 60/120fps scrolling!
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .crossfade(120)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = photo.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (photo.isEncrypted) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Encrypted photo",
                tint = TgWarning,
                modifier = Modifier.size(28.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = photo.fileName,
                tint = TgTextSecondary.copy(alpha = 0.55f),
                modifier = Modifier.size(28.dp)
            )
        }

        if (photo.status == FileStatus.UPLOADING) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = TgPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun VideoTile(
    video: TeleFile,
    thumbPath: String?,
    onVisible: () -> Unit,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val context = LocalContext.current

    LaunchedEffect(video.id) {
        onVisible()
    }

    val thumbFile = remember(thumbPath, video.isEncrypted) {
        if (video.isEncrypted) null else thumbPath?.takeIf { File(it).exists() }?.let { File(it) }
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = TgSurface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1E2D3D), Color(0xFF2B1F3A))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (thumbFile != null) {
                    val req = remember(thumbFile) {
                        ImageRequest.Builder(context)
                            .data(thumbFile)
                            .size(480)
                            .crossfade(120)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = video.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier.size(56.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play video",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                if (video.isEncrypted) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Encrypted",
                        tint = TgWarning,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(16.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.fileName.removeSuffix(".enc"),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = TgTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = FileUtils.formatSize(video.fileSize),
                        style = MaterialTheme.typography.labelSmall,
                        color = TgTextSecondary
                    )
                }
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Options",
                        tint = TgTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(message: String, subtitle: String) {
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
                text = message,
                style = MaterialTheme.typography.titleMedium,
                color = TgTextSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TgTextSecondary.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun SheetActionItem(
    icon: ImageVector,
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

/**
 * "Download All" chooser: pick a bucket (All / Photos / Videos / Audio /
 * Documents & PDFs / ZIP,APK & Others) and everything in it downloads in
 * one tap into its own phone folder.
 */
@Composable
private fun BulkDownloadDialog(
    doneFiles: List<TeleFile>,
    initialCategory: BulkDownloadCategory,
    isBulkRunning: Boolean,
    onDismiss: () -> Unit,
    onStart: (BulkDownloadCategory) -> Unit
) {
    var selected by remember(initialCategory) { mutableStateOf(initialCategory) }

    val options = remember(doneFiles) {
        BulkDownloadCategory.entries.map { category ->
            val matched = doneFiles.filter { file ->
                category.matches(FileUtils.categorize(file.fileName, file.mimeType))
            }
            Triple(category, matched.size, matched.sumOf { it.fileSize })
        }
    }
    val selectedOption = options.firstOrNull { it.first == selected }
    val selectedCount = selectedOption?.second ?: 0
    val selectedSize = selectedOption?.third ?: 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TgSurface,
        title = {
            Text(
                "Download All to Phone",
                color = TgTextPrimary,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isBulkRunning) {
                        "A Download All is already running — cancel it from the progress card first."
                    } else {
                        "One tap downloads everything in the selected group from Telegram into separate folders on your phone."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TgTextSecondary
                )
                options.forEach { (category, count, size) ->
                    val isSelected = selected == category
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                TgPrimary.copy(alpha = 0.16f)
                            } else {
                                TgSurfaceVariant
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isBulkRunning && count > 0) { selected = category }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = if (!isBulkRunning && count > 0) {
                                    { selected = category }
                                } else {
                                    null
                                },
                                enabled = !isBulkRunning && count > 0,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = TgPrimary,
                                    unselectedColor = TgTextSecondary
                                )
                            )
                            Icon(
                                imageVector = bulkCategoryIcon(category),
                                contentDescription = null,
                                tint = TgPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = category.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = TgTextPrimary
                                )
                                Text(
                                    text = when (category) {
                                        BulkDownloadCategory.ALL ->
                                            "Sorted automatically into Pictures, Movies, Music, Documents & Download"
                                        BulkDownloadCategory.PHOTOS -> "Saved to Pictures/Adrive (opens in Gallery)"
                                        BulkDownloadCategory.VIDEOS -> "Saved to Movies/Adrive (opens in Gallery)"
                                        BulkDownloadCategory.AUDIO -> "Saved to Music/Adrive"
                                        BulkDownloadCategory.DOCUMENTS -> "Saved to Documents/Adrive"
                                        BulkDownloadCategory.OTHERS -> "Saved to Download/Adrive"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TgTextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (count > 0) TgTextPrimary else TgTextSecondary
                                )
                                Text(
                                    text = FileUtils.formatSize(size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TgTextSecondary
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "Files already on your phone are skipped automatically. " +
                        "Original backup folders (DCIM/Camera, WhatsApp, Screenshots…) are kept inside each folder.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TgTextSecondary
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onStart(selected) },
                enabled = !isBulkRunning && selectedCount > 0
            ) {
                Text(
                    text = if (selectedCount > 0) {
                        "Download $selectedCount file(s)"
                    } else {
                        "Nothing to download"
                    },
                    color = TgPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TgTextSecondary)
            }
        }
    )
}

private fun bulkCategoryIcon(category: BulkDownloadCategory): ImageVector = when (category) {
    BulkDownloadCategory.ALL -> Icons.Rounded.Download
    BulkDownloadCategory.PHOTOS -> Icons.Rounded.Image
    BulkDownloadCategory.VIDEOS -> Icons.Rounded.Videocam
    BulkDownloadCategory.AUDIO -> Icons.Rounded.MusicNote
    BulkDownloadCategory.DOCUMENTS -> Icons.Rounded.Description
    BulkDownloadCategory.OTHERS -> Icons.Rounded.Archive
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
