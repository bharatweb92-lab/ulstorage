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
import com.teledrive.my.data.FileStatus
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.components.ActiveTransfer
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
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyTeleDriveApp
    private val dao = app.database.fileDao()
    private val prefs = app.prefs
    private val telegram = app.telegramClient
    private val workManager = WorkManager.getInstance(application)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val files: StateFlow<List<TeleFile>> = _searchQuery
        .flatMapLatest { q ->
            if (q.isBlank()) dao.observeAll() else dao.search(q.trim())
        }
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

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val _shareIntent = MutableSharedFlow<Intent>(extraBufferCapacity = 2)
    val shareIntent = _shareIntent.asSharedFlow()

    init {
        viewModelScope.launch {
            if (prefs.isLoggedIn) {
                telegram.ensureStarted()
                if (!prefs.hasInitialSyncCompleted) {
                    syncChannelHistory()
                }
                // Check auto-backup folder on app open
                app.triggerImmediateBackupCheck()
            }
        }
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
                val remoteFiles = telegram.scanChannelHistory(maxMessages = 1000)
                val existingIds = dao.getAllMessageIds().toHashSet()
                val newFiles = remoteFiles.filter { it.messageId !in existingIds }
                if (newFiles.isNotEmpty()) {
                    dao.insertAll(newFiles)
                }
                prefs.hasInitialSyncCompleted = true
                if (newFiles.isNotEmpty()) {
                    _messages.tryEmit("Synced ${newFiles.size} file(s) from Telegram")
                }
            }.onFailure { err ->
                _messages.tryEmit("Sync failed: ${err.message ?: "Network error"}")
            }
            _isRefreshing.value = false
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

    fun downloadFile(file: TeleFile) {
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
                _shareIntent.tryEmit(Intent.createChooser(intent, "Share ${shareName}"))
            }.onFailure { err ->
                _activeDownload.value = null
                _messages.tryEmit("Could not share: ${err.message ?: "Error"}")
            }
        }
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
