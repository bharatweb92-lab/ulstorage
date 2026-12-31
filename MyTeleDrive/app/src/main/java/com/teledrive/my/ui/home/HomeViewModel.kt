package com.teledrive.my.ui.home

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.CryptoHelper
import com.teledrive.my.data.FileCategory
import com.teledrive.my.data.FileStatus
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.components.ActiveTransfer
import com.teledrive.my.data.BulkDownloadCategory
import com.teledrive.my.worker.BulkDownloadWorker
import com.teledrive.my.worker.NotificationHelper
import com.teledrive.my.worker.UploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

enum class HomeTab(val label: String) {
    FILES("Files"),
    GALLERY("Gallery"),
    VIDEOS("Videos")
}

enum class FileFilterChip(val label: String) {
    ALL("All"),
    PDF("PDF"),
    DOCS("Docs"),
    AUDIO("Audio"),
    ZIP("ZIP"),
    APK("APK")
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyTeleDriveApp
    private val dao = app.database.fileDao()
    private val prefs = app.prefs
    private val telegram = app.telegramClient
    private val workManager = WorkManager.getInstance(application)

    private val _selectedTab = MutableStateFlow(HomeTab.FILES)
    val selectedTab: StateFlow<HomeTab> = _selectedTab.asStateFlow()

    private val _selectedFilter = MutableStateFlow(FileFilterChip.ALL)
    val selectedFilter: StateFlow<FileFilterChip> = _selectedFilter.asStateFlow()

    private val _selectedFolder = MutableStateFlow<String?>(null)
    val selectedFolder: StateFlow<String?> = _selectedFolder.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val cloudFolders: StateFlow<List<String>> = dao.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val files: StateFlow<List<TeleFile>> = _searchQuery
        .flatMapLatest { q ->
            if (q.isBlank()) dao.observeAll() else dao.search(q.trim())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val galleryPhotos: StateFlow<List<TeleFile>> = files
        .map { list ->
            list.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.PHOTO }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val videoFiles: StateFlow<List<TeleFile>> = files
        .map { list ->
            list.filter { FileUtils.categorize(it.fileName, it.mimeType) == FileCategory.VIDEO }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documentFiles: StateFlow<List<TeleFile>> = files
        .map { list ->
            list.filter {
                val cat = FileUtils.categorize(it.fileName, it.mimeType)
                cat != FileCategory.PHOTO && cat != FileCategory.VIDEO
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Every DONE backup file ignoring search — used for Download All counts. */
    val allDoneFiles: StateFlow<List<TeleFile>> = dao.observeByStatus(FileStatus.DONE)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalSize: StateFlow<Long> = dao.observeTotalSize()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val fileCount: StateFlow<Int> = dao.observeDoneCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val connectionLabel: StateFlow<String> = telegram.connectionLabel

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _activeDownload = MutableStateFlow<ActiveTransfer?>(null)
    val activeDownload: StateFlow<ActiveTransfer?> = _activeDownload.asStateFlow()

    val activeUpload: StateFlow<ActiveTransfer?> = workManager
        .getWorkInfosByTagFlow(UploadWorker.TAG_UPLOAD)
        .map { list ->
            val running = list.firstOrNull { it.state == WorkInfo.State.RUNNING }
            if (running != null) {
                val p = running.progress
                val name = p.getString(UploadWorker.KEY_DISPLAY_NAME) ?: "Uploading..."
                val pct = p.getInt(UploadWorker.KEY_PROGRESS, 0)
                val status = p.getString(UploadWorker.KEY_STATUS_TEXT) ?: "$pct%"
                val fw = p.getLong(UploadWorker.KEY_FLOOD_WAIT_SECONDS, 0L)
                ActiveTransfer(
                    fileName = name,
                    progressPercent = pct,
                    statusText = status,
                    floodWaitSeconds = fw
                )
            } else {
                val queued = list.count { it.state == WorkInfo.State.ENQUEUED }
                if (queued > 0) {
                    ActiveTransfer(
                        fileName = "$queued file(s) queued",
                        progressPercent = 0,
                        statusText = "Waiting to upload..."
                    )
                } else {
                    null
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** One-tap Download All progress, driven by [BulkDownloadWorker] WorkManager info. */
    val bulkDownload: StateFlow<ActiveTransfer?> = workManager
        .getWorkInfosByTagFlow(BulkDownloadWorker.TAG_BULK_DOWNLOAD)
        .map { list ->
            val running = list.firstOrNull { it.state == WorkInfo.State.RUNNING }
            if (running != null) {
                val p = running.progress
                ActiveTransfer(
                    fileName = p.getString(BulkDownloadWorker.KEY_DISPLAY_NAME) ?: "Download All",
                    progressPercent = p.getInt(BulkDownloadWorker.KEY_PROGRESS, 0),
                    statusText = p.getString(BulkDownloadWorker.KEY_STATUS_TEXT) ?: "Downloading...",
                    isDownload = true
                )
            } else {
                val queued = list.count { it.state == WorkInfo.State.ENQUEUED }
                if (queued > 0) {
                    ActiveTransfer(
                        fileName = "Download All",
                        progressPercent = 0,
                        statusText = "Waiting to download...",
                        isDownload = true
                    )
                } else {
                    null
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val _externalIntent = MutableSharedFlow<Intent>(extraBufferCapacity = 2)
    val externalIntent = _externalIntent.asSharedFlow()

    private val _photoThumbPaths = MutableStateFlow<Map<Long, String>>(emptyMap())
    val photoThumbPaths: StateFlow<Map<Long, String>> = _photoThumbPaths.asStateFlow()

    private val _isBackupPaused = MutableStateFlow(prefs.fullBackupPaused)
    val isBackupPaused: StateFlow<Boolean> = _isBackupPaused.asStateFlow()

    val backupQueueCount: StateFlow<Int> = workManager
        .getWorkInfosByTagFlow(UploadWorker.TAG_BACKUP_UPLOAD)
        .map { list ->
            list.count { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Fast 2-tier prefetch limiter: thumbnails (priority 20) + full-res (priority 4)
    private val thumbSemaphore = Semaphore(6)
    private val prefetchSemaphore = Semaphore(4)
    private val neighborSemaphore = Semaphore(3)
    private val thumbingIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val prefetchingIds = Collections.synchronizedSet(mutableSetOf<Long>())

    init {
        viewModelScope.launch {
            if (prefs.isLoggedIn) {
                telegram.ensureStarted()
                if (!prefs.hasInitialSyncCompleted) {
                    syncChannelHistory()
                }
                app.triggerImmediateBackupCheck()
            }
        }
    }

    fun selectTab(tab: HomeTab) {
        _selectedTab.value = tab
    }

    fun selectFilter(filter: FileFilterChip) {
        _selectedFilter.value = filter
        _selectedFolder.value = null
    }

    fun selectFolder(folder: String?) {
        _selectedFolder.value = folder
        if (folder != null) {
            _selectedFilter.value = FileFilterChip.ALL
        }
    }

    fun toggleBackupPaused() {
        val next = !prefs.fullBackupPaused
        prefs.fullBackupPaused = next
        _isBackupPaused.value = next
        if (next) {
            UploadWorker.cancelPendingBackups(app)
            _messages.tryEmit("Full-phone backup paused")
        } else {
            app.triggerImmediateBackupCheck()
            _messages.tryEmit("Full-phone backup resumed")
        }
    }

    fun refreshBackupPausedState() {
        _isBackupPaused.value = prefs.fullBackupPaused
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun syncChannelHistory() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            runCatching {
                val ready = telegram.awaitReady(timeoutMs = 25_000L)
                if (!ready) throw IllegalStateException("Telegram is not connected yet")
                val (remoteFiles, reachedEnd) = telegram.scanChannelHistory(maxMessages = 5000)
                val existingIds = dao.getAllMessageIds().toHashSet()
                val newFiles = remoteFiles.filter { it.messageId !in existingIds }
                if (newFiles.isNotEmpty()) {
                    dao.insertAll(newFiles)
                }
                // Reconcile files deleted directly inside Telegram when we scanned the full channel
                if (reachedEnd) {
                    val activeIds = remoteFiles.map { it.messageId }.filter { it > 0L }
                    if (activeIds.isEmpty()) {
                        dao.deleteAllDone()
                    } else if (activeIds.size <= 900) {
                        dao.deleteDoneNotIn(activeIds)
                    } else {
                        val activeSet = activeIds.toHashSet()
                        val localDone = dao.getAllMessageIds().filter { it !in activeSet }
                        for (removedId in localDone) {
                            dao.deleteByMessageId(removedId)
                        }
                    }
                }
                prefs.hasInitialSyncCompleted = true
                val chTitle = prefs.channelTitle.ifBlank { "My TeleDrive" }
                if (newFiles.isNotEmpty()) {
                    _messages.tryEmit("Restored ${newFiles.size} file(s) from \"$chTitle\"")
                } else {
                    _messages.tryEmit("All synced with \"$chTitle\" (${remoteFiles.size} files)")
                }
            }.onFailure { err ->
                _messages.tryEmit("Sync failed: ${err.message ?: "Network error"}")
            }
            _isRefreshing.value = false
        }
    }

    fun prefetchPhoto(file: TeleFile) {
        if (file.status != FileStatus.DONE || file.isEncrypted) return
        if (CryptoHelper.isEncryptedFileName(file.fileName)) return
        if (!file.localPath.isNullOrBlank() && File(file.localPath).exists()) return

        // Tier 1: Ultra-fast tiny Telegram thumbnail (~15-35 KB)
        if (!_photoThumbPaths.value.containsKey(file.id) && thumbingIds.add(file.id)) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    thumbSemaphore.withPermit {
                        if (!telegram.awaitReady(timeoutMs = 12_000L)) return@withPermit
                        val thumb = telegram.downloadThumbnail(file.messageId, priority = 20)
                        if (thumb != null && thumb.exists()) {
                            _photoThumbPaths.value = _photoThumbPaths.value + (file.id to thumb.absolutePath)
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    thumbingIds.remove(file.id)
                }
            }
        }

        // Tier 2: Background full-res prefetch for instant tap-to-open (photos only, not huge videos)
        if (FileUtils.categorize(file.fileName, file.mimeType) != FileCategory.PHOTO) return
        if (!prefetchingIds.add(file.id)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                prefetchSemaphore.withPermit {
                    if (!telegram.awaitReady(timeoutMs = 15_000L)) return@withPermit
                    val cached = telegram.downloadFile(
                        remoteFileId = file.fileId,
                        messageId = file.messageId,
                        priority = 4
                    )
                    if (cached.exists()) {
                        dao.updateLocalPath(file.id, cached.absolutePath)
                    }
                }
            } catch (_: Exception) {
                // Non-fatal: user can still tap to load fullscreen
            } finally {
                prefetchingIds.remove(file.id)
            }
        }
    }

    /** High-priority prefetch for adjacent images inside the fullscreen swipe gallery. */
    fun prefetchNeighbor(file: TeleFile) {
        if (file.status != FileStatus.DONE || file.isEncrypted) return
        if (!file.localPath.isNullOrBlank() && File(file.localPath).exists()) return
        if (!prefetchingIds.add(file.id)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                neighborSemaphore.withPermit {
                    if (!telegram.awaitReady(timeoutMs = 15_000L)) return@withPermit
                    val cached = telegram.downloadFile(
                        remoteFileId = file.fileId,
                        messageId = file.messageId,
                        priority = 16
                    )
                    if (cached.exists()) {
                        dao.updateLocalPath(file.id, cached.absolutePath)
                    }
                }
            } catch (_: Exception) {
            } finally {
                prefetchingIds.remove(file.id)
            }
        }
    }

    /**
     * Resolves a file for in-app viewing (Image, Video, Audio, PDF, Text).
     * Returns cached copy if available, otherwise downloads from Telegram.
     * Transparently decrypts `.enc` files when password is configured.
     */
    suspend fun resolveFileForViewing(
        file: TeleFile,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = getApplication<Application>()
            val existing = file.localPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { File(it) }
            val cachedFile = if (existing != null) {
                onProgress(100)
                existing
            } else {
                val ready = telegram.awaitReady(timeoutMs = 25_000L)
                if (!ready) throw IllegalStateException("Telegram is not connected")
                telegram.downloadFile(
                    remoteFileId = file.fileId,
                    messageId = file.messageId,
                    onProgress = { _, _, pct -> onProgress(pct) }
                ).also {
                    dao.updateLocalPath(file.id, it.absolutePath)
                }
            }
            val (prepared, _, _) = preparePossiblyDecryptedFile(ctx, cachedFile, file)
            prepared
        }
    }

    fun enqueueUploads(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            var queued = 0
            for (uri in uris) {
                runCatching {
                    val copied = FileUtils.copyUriToCache(context, uri)
                    UploadWorker.enqueueFromLocalFile(
                        context = context,
                        file = copied.file,
                        displayName = copied.displayName
                    )
                    queued++
                }.onFailure {
                    _messages.tryEmit("Could not read a selected file")
                }
            }
            if (queued > 0) {
                _messages.tryEmit("Added $queued ${if (queued == 1) "file" else "files"} to upload queue")
            }
        }
    }

    fun retryUpload(file: TeleFile) {
        val localPath = file.localPath
        if (localPath.isNullOrBlank() || !File(localPath).exists()) {
            _messages.tryEmit("Original file is no longer cached. Please pick it again.")
            return
        }
        UploadWorker.enqueueFromLocalFile(
            context = getApplication(),
            file = File(localPath),
            displayName = file.fileName.removeSuffix(".enc"),
            dbRowId = file.id
        )
        _messages.tryEmit("Retrying ${file.fileName}...")
    }

    /**
     * ONE-TAP Download All: downloads every DONE backup file in [category]
     * (Photos / Videos / Audio / Documents & PDFs / ZIP,APK & Others / All)
     * into its separate phone folder via [BulkDownloadWorker].
     * Files already saved on the phone are skipped automatically by the worker.
     */
    fun startBulkDownload(category: BulkDownloadCategory) {
        if (bulkDownload.value != null) {
            _messages.tryEmit("Download All is already in progress")
            return
        }
        if (_activeDownload.value != null) {
            _messages.tryEmit("A single-file download is in progress — wait for it to finish")
            return
        }
        val matching = allDoneFiles.value.filter { file ->
            file.status == FileStatus.DONE &&
                category.matches(FileUtils.categorize(file.fileName, file.mimeType))
        }
        if (matching.isEmpty()) {
            _messages.tryEmit("No ${category.label.lowercase()} in your backup to download")
            return
        }
        val context = getApplication<Application>()
        BulkDownloadWorker.enqueue(context, category)
        val totalSize = matching.sumOf { it.fileSize }
        _messages.tryEmit(
            "Download All started: ${matching.size} ${category.label.lowercase()} " +
                "(${FileUtils.formatSize(totalSize)}) → ${categoryDestinationHint(category)}"
        )
    }

    fun cancelBulkDownload() {
        BulkDownloadWorker.cancel(getApplication())
        _messages.tryEmit("Download All cancelled")
    }

    fun downloadFile(file: TeleFile) {
        if (bulkDownload.value != null) {
            _messages.tryEmit("Download All is in progress — cancel it first to download one file")
            return
        }
        if (_activeDownload.value != null) {
            _messages.tryEmit("Another download is already in progress")
            return
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _activeDownload.value = ActiveTransfer(
                fileName = file.fileName,
                progressPercent = 0,
                statusText = "Starting download...",
                isDownload = true
            )
            runCatching {
                val ready = telegram.awaitReady(timeoutMs = 25_000L)
                if (!ready) throw IllegalStateException("Telegram is not connected")

                val localCached = telegram.downloadFile(
                    remoteFileId = file.fileId,
                    messageId = file.messageId,
                    onProgress = { got, total, pct ->
                        _activeDownload.value = ActiveTransfer(
                            fileName = file.fileName,
                            progressPercent = pct,
                            statusText = "${FileUtils.formatSize(got)} / ${FileUtils.formatSize(total)} ($pct%)",
                            isDownload = true
                        )
                        NotificationHelper.notifyDownloadProgress(ctx, file.fileName, pct)
                    }
                )

                val (finalSource, finalName, finalMime) = preparePossiblyDecryptedFile(ctx, localCached, file)
                val savedLocation = withContext(Dispatchers.IO) {
                    FileUtils.saveToDownloads(ctx, finalSource, finalName, finalMime)
                }
                dao.updateLocalPath(file.id, localCached.absolutePath)
                NotificationHelper.notifyDownloadComplete(ctx, finalName, savedLocation)
                _messages.tryEmit("Saved to $savedLocation")
            }.onFailure { err ->
                _messages.tryEmit("Download failed: ${err.message ?: "Error"}")
            }
            _activeDownload.value = null
        }
    }

    /**
     * Opens any file (DOCX, XLSX, PPTX, ZIP, APK, PDF, Video, etc.) using an installed Android app.
     */
    fun openWithExternalApp(file: TeleFile) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            runCatching {
                val existing = file.localPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { File(it) }
                val cachedFile = if (existing != null) {
                    existing
                } else {
                    _activeDownload.value = ActiveTransfer(
                        fileName = file.fileName,
                        progressPercent = 0,
                        statusText = "Downloading to open...",
                        isDownload = true
                    )
                    telegram.downloadFile(
                        remoteFileId = file.fileId,
                        messageId = file.messageId,
                        onProgress = { got, total, pct ->
                            _activeDownload.value = ActiveTransfer(
                                fileName = file.fileName,
                                progressPercent = pct,
                                statusText = "${FileUtils.formatSize(got)} / ${FileUtils.formatSize(total)} ($pct%)",
                                isDownload = true
                            )
                        }
                    ).also {
                        dao.updateLocalPath(file.id, it.absolutePath)
                    }
                }
                _activeDownload.value = null

                val (source, openName, openMime) = preparePossiblyDecryptedFile(ctx, cachedFile, file)
                val openDir = File(ctx.cacheDir, "open").apply { mkdirs() }
                val openCopy = File(openDir, FileUtils.sanitizeFileName(openName))
                withContext(Dispatchers.IO) {
                    source.copyTo(openCopy, overwrite = true)
                }
                val contentUri = FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    openCopy
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, openMime.ifBlank { FileUtils.guessMimeTypeFromName(openName) })
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                _externalIntent.tryEmit(Intent.createChooser(intent, "Open $openName with..."))
            }.onFailure { err ->
                _activeDownload.value = null
                _messages.tryEmit("Could not open: ${err.message ?: "No compatible app found"}")
            }
        }
    }

    fun shareFile(file: TeleFile) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            runCatching {
                val existing = file.localPath?.takeIf { it.isNotBlank() && File(it).exists() }?.let { File(it) }
                val cachedFile = if (existing != null) {
                    existing
                } else {
                    _activeDownload.value = ActiveTransfer(
                        fileName = file.fileName,
                        progressPercent = 0,
                        statusText = "Preparing file to share...",
                        isDownload = true
                    )
                    telegram.downloadFile(
                        remoteFileId = file.fileId,
                        messageId = file.messageId,
                        onProgress = { got, total, pct ->
                            _activeDownload.value = ActiveTransfer(
                                fileName = file.fileName,
                                progressPercent = pct,
                                statusText = "${FileUtils.formatSize(got)} / ${FileUtils.formatSize(total)} ($pct%)",
                                isDownload = true
                            )
                        }
                    ).also {
                        dao.updateLocalPath(file.id, it.absolutePath)
                    }
                }
                _activeDownload.value = null

                val (shareSource, shareName, shareMime) = preparePossiblyDecryptedFile(ctx, cachedFile, file)
                val shareDir = File(ctx.cacheDir, "share").apply { mkdirs() }
                val shareCopy = File(shareDir, FileUtils.sanitizeFileName(shareName))
                withContext(Dispatchers.IO) {
                    shareSource.copyTo(shareCopy, overwrite = true)
                }
                val contentUri = FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    shareCopy
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = shareMime
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                _externalIntent.tryEmit(Intent.createChooser(intent, "Share $shareName"))
            }.onFailure { err ->
                _activeDownload.value = null
                _messages.tryEmit("Could not share: ${err.message ?: "Error"}")
            }
        }
    }

    private fun categoryDestinationHint(category: BulkDownloadCategory): String =
        if (category == BulkDownloadCategory.ALL) {
            "Pictures/Adrive, Movies/Adrive, Documents/Adrive & more"
        } else {
            category.defaultRelativePath
        }

    private suspend fun preparePossiblyDecryptedFile(
        ctx: Context,
        cachedFile: File,
        teleFile: TeleFile
    ): Triple<File, String, String> {
        if (!teleFile.isEncrypted && !CryptoHelper.isEncryptedFileName(teleFile.fileName)) {
            return Triple(cachedFile, teleFile.fileName, teleFile.mimeType)
        }
        val pwd = prefs.encryptionPassword
        if (pwd.isBlank()) {
            throw IllegalStateException("Set your decryption password in Settings first")
        }
        val origName = teleFile.fileName.removeSuffix(".enc").ifBlank { "decrypted_file" }
        val decDir = File(ctx.cacheDir, "decrypted").apply { mkdirs() }
        val outFile = File(decDir, FileUtils.sanitizeFileName(origName))
        withContext(Dispatchers.IO) {
            CryptoHelper.decryptFile(cachedFile, outFile, pwd)
        }
        return Triple(outFile, origName, FileUtils.guessMimeTypeFromName(origName))
    }

    fun deleteFile(file: TeleFile) {
        viewModelScope.launch {
            runCatching {
                if (file.messageId > 0L && file.status == FileStatus.DONE) {
                    val ready = telegram.awaitReady(timeoutMs = 20_000L)
                    if (!ready) throw IllegalStateException("Not connected to Telegram")
                    telegram.deleteMessage(file.messageId)
                }
                dao.deleteById(file.id)
                _messages.tryEmit("Deleted ${file.fileName}")
            }.onFailure { err ->
                _messages.tryEmit("Delete failed: ${err.message ?: "Error"}")
            }
        }
    }
}
