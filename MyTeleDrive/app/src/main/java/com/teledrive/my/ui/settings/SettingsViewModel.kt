package com.teledrive.my.ui.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.ChannelOption
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.FolderScanSummary
import com.teledrive.my.data.FullBackupScanner
import com.teledrive.my.data.PhoneScanResult
import com.teledrive.my.worker.UploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val maskedApiId: String = "",
    val apiIdRaw: String = "",
    val apiHashRaw: String = "",
    val configuredChannel: String = "",
    val channelTitle: String = "",
    val channelId: Long = 0L,
    val userLabel: String = "",
    val wifiOnly: Boolean = true,
    val autoBackupEnabled: Boolean = false,
    val backupFolderName: String = "",
    val cacheSizeLabel: String = "0 B",
    val encryptionEnabled: Boolean = false,
    val hasEncryptionPassword: Boolean = false,
    val availableChannels: List<ChannelOption> = emptyList(),
    val isLoadingChannels: Boolean = false,
    val isResyncing: Boolean = false,
    // Full-Phone Backup (v2.0)
    val hasAllFilesAccess: Boolean = false,
    val fullBackupEnabled: Boolean = false,
    val fullBackupPaused: Boolean = false,
    val chargingOnly: Boolean = false,
    val backupIntervalMinutes: Long = 60L,
    val maxBackupFileSizeMb: Int = 0,
    val lastBackupLabel: String = "Never",
    val backupPhotosEnabled: Boolean = true,
    val backupVideosEnabled: Boolean = true,
    val backupWhatsappEnabled: Boolean = true,
    val backupDownloadsEnabled: Boolean = true,
    val backupDocsEnabled: Boolean = true,
    val backupCustomFoldersEnabled: Boolean = false,
    val excludedFolders: Set<String> = emptySet(),
    val isScanningPhone: Boolean = false,
    val scanResult: PhoneScanResult? = null
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyTeleDriveApp
    private val prefs = app.prefs
    private val telegram = app.telegramClient
    private val dao = app.database.fileDao()

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    init {
        refresh()
        viewModelScope.launch {
            telegram.currentUserLabel.collect { label ->
                _uiState.update { it.copy(userLabel = label) }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val cacheBytes = withContext(Dispatchers.IO) {
                FileUtils.getCacheSizeBytes(app)
            }
            val lastTime = prefs.lastBackupTime
            val lastLabel = if (lastTime > 0L) FileUtils.formatDate(lastTime) else "Never"
            _uiState.update { current ->
                current.copy(
                    maskedApiId = prefs.maskedApiId(),
                    apiIdRaw = if (prefs.apiId > 0) prefs.apiId.toString() else "",
                    apiHashRaw = prefs.apiHash,
                    configuredChannel = prefs.configuredChannel,
                    channelTitle = prefs.channelTitle.ifBlank { "My TeleDrive (auto)" },
                    channelId = prefs.channelId,
                    userLabel = telegram.currentUserLabel.value,
                    wifiOnly = prefs.wifiOnly,
                    autoBackupEnabled = prefs.autoBackupEnabled,
                    backupFolderName = prefs.backupFolderName.ifBlank {
                        if (prefs.backupFolderUri != null) "Selected folder" else "None selected"
                    },
                    cacheSizeLabel = FileUtils.formatSize(cacheBytes),
                    encryptionEnabled = prefs.encryptionEnabled,
                    hasEncryptionPassword = prefs.encryptionPassword.isNotBlank(),
                    hasAllFilesAccess = FullBackupScanner.hasAllFilesAccess(),
                    fullBackupEnabled = prefs.fullBackupEnabled,
                    fullBackupPaused = prefs.fullBackupPaused,
                    chargingOnly = prefs.chargingOnly,
                    backupIntervalMinutes = prefs.backupIntervalMinutes,
                    maxBackupFileSizeMb = prefs.maxBackupFileSizeMb,
                    lastBackupLabel = lastLabel,
                    backupPhotosEnabled = prefs.backupPhotosEnabled,
                    backupVideosEnabled = prefs.backupVideosEnabled,
                    backupWhatsappEnabled = prefs.backupWhatsappEnabled,
                    backupDownloadsEnabled = prefs.backupDownloadsEnabled,
                    backupDocsEnabled = prefs.backupDocsEnabled,
                    backupCustomFoldersEnabled = prefs.backupCustomFoldersEnabled,
                    excludedFolders = prefs.excludedFolders
                )
            }
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.wifiOnly = enabled
        _uiState.update { it.copy(wifiOnly = enabled) }
        if (prefs.autoBackupEnabled || prefs.fullBackupEnabled) {
            app.schedulePeriodicBackup()
        }
    }

    fun setFullBackupEnabled(enabled: Boolean) {
        if (enabled && !FullBackupScanner.hasAllFilesAccess()) {
            _messages.tryEmit("Tap \"Grant All Files Access\" first")
            return
        }
        prefs.fullBackupEnabled = enabled
        if (enabled) prefs.fullBackupPaused = false
        _uiState.update { it.copy(fullBackupEnabled = enabled, fullBackupPaused = prefs.fullBackupPaused) }
        if (enabled) {
            app.schedulePeriodicBackup()
            _messages.tryEmit("Full-Phone Backup enabled! Tap \"Scan Phone & Preview\" to start.")
        } else {
            UploadWorker.cancelPendingBackups(app)
            if (!prefs.autoBackupEnabled) app.cancelPeriodicBackup()
            _messages.tryEmit("Full-Phone Backup turned off")
        }
    }

    fun toggleFullBackupPaused() {
        val next = !prefs.fullBackupPaused
        prefs.fullBackupPaused = next
        _uiState.update { it.copy(fullBackupPaused = next) }
        if (next) {
            UploadWorker.cancelPendingBackups(app)
            _messages.tryEmit("Backup paused")
        } else {
            app.triggerImmediateBackupCheck()
            _messages.tryEmit("Backup resumed")
        }
    }

    fun setChargingOnly(enabled: Boolean) {
        prefs.chargingOnly = enabled
        _uiState.update { it.copy(chargingOnly = enabled) }
        if (prefs.autoBackupEnabled || prefs.fullBackupEnabled) {
            app.schedulePeriodicBackup()
        }
    }

    fun setBackupIntervalMinutes(minutes: Long) {
        prefs.backupIntervalMinutes = minutes
        _uiState.update { it.copy(backupIntervalMinutes = minutes) }
        if (prefs.fullBackupEnabled) {
            app.schedulePeriodicBackup()
        }
    }

    fun setMaxBackupFileSizeMb(mb: Int) {
        prefs.maxBackupFileSizeMb = mb
        _uiState.update { it.copy(maxBackupFileSizeMb = mb) }
    }

    fun setCategoryEnabled(category: String, enabled: Boolean) {
        when (category) {
            "photos" -> {
                prefs.backupPhotosEnabled = enabled
                _uiState.update { it.copy(backupPhotosEnabled = enabled) }
            }
            "videos" -> {
                prefs.backupVideosEnabled = enabled
                _uiState.update { it.copy(backupVideosEnabled = enabled) }
            }
            "whatsapp" -> {
                prefs.backupWhatsappEnabled = enabled
                _uiState.update { it.copy(backupWhatsappEnabled = enabled) }
            }
            "downloads" -> {
                prefs.backupDownloadsEnabled = enabled
                _uiState.update { it.copy(backupDownloadsEnabled = enabled) }
            }
            "docs" -> {
                prefs.backupDocsEnabled = enabled
                _uiState.update { it.copy(backupDocsEnabled = enabled) }
            }
            "custom" -> {
                prefs.backupCustomFoldersEnabled = enabled
                _uiState.update { it.copy(backupCustomFoldersEnabled = enabled) }
            }
        }
    }

    fun toggleFolderExcluded(folder: String) {
        val current = HashSet(prefs.excludedFolders)
        if (!current.add(folder)) {
            current.remove(folder)
        }
        prefs.excludedFolders = current
        _uiState.update { it.copy(excludedFolders = current) }
    }

    fun scanPhonePreview() {
        if (!FullBackupScanner.hasAllFilesAccess()) {
            _messages.tryEmit("Please grant All Files Access first")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningPhone = true, scanResult = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    FullBackupScanner.scanPhone(prefs, dao, includeAlreadyBackedUp = false)
                }
            }.onSuccess { result ->
                _uiState.update { it.copy(isScanningPhone = false, scanResult = result) }
            }.onFailure { err ->
                _uiState.update { it.copy(isScanningPhone = false) }
                _messages.tryEmit("Scan failed: ${err.message ?: "Error"}")
            }
        }
    }

    fun clearScanPreview() {
        _uiState.update { it.copy(scanResult = null) }
    }

    fun startFullBackupFromPreview() {
        val result = _uiState.value.scanResult ?: return
        val excluded = prefs.excludedFolders
        val toQueue = result.items.filter { it.relativeFolder !in excluded }
        if (toQueue.isEmpty()) {
            _messages.tryEmit("No files selected to back up")
            clearScanPreview()
            return
        }
        prefs.fullBackupEnabled = true
        prefs.fullBackupPaused = false
        app.schedulePeriodicBackup()
        viewModelScope.launch(Dispatchers.IO) {
            for (item in toQueue) {
                UploadWorker.enqueueFromLocalFile(
                    context = app,
                    file = item.file,
                    displayName = item.file.name,
                    isAutoBackup = true,
                    fingerprint = item.fingerprint,
                    folderName = item.relativeFolder
                )
            }
            prefs.lastBackupTime = System.currentTimeMillis()
        }
        _uiState.update { it.copy(fullBackupEnabled = true, fullBackupPaused = false, scanResult = null) }
        _messages.tryEmit("Queued ${toQueue.size} files for Full-Phone Backup!")
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        if (enabled && prefs.backupFolderUri.isNullOrBlank()) {
            _messages.tryEmit("Please select a backup folder first")
            return
        }
        prefs.autoBackupEnabled = enabled
        _uiState.update { it.copy(autoBackupEnabled = enabled) }
        if (enabled) {
            app.schedulePeriodicBackup()
            app.triggerImmediateBackupCheck()
            _messages.tryEmit("Auto-backup enabled (checks every 15 min)")
        } else {
            app.cancelPeriodicBackup()
            _messages.tryEmit("Auto-backup paused")
        }
    }

    fun onBackupFolderSelected(uri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(uri, flags)
        }
        val doc = DocumentFile.fromTreeUri(app, uri)
        val displayName = doc?.name ?: uri.lastPathSegment ?: "Backup folder"
        prefs.backupFolderUri = uri.toString()
        prefs.backupFolderName = displayName
        _uiState.update { it.copy(backupFolderName = displayName) }
        _messages.tryEmit("Backup folder set to $displayName")
        if (prefs.autoBackupEnabled) {
            app.schedulePeriodicBackup()
            app.triggerImmediateBackupCheck()
        }
    }

    fun backupNow() {
        if (prefs.backupFolderUri.isNullOrBlank()) {
            _messages.tryEmit("Select a backup folder first")
            return
        }
        app.triggerImmediateBackupCheck()
        _messages.tryEmit("Scanning backup folder...")
    }

    fun saveEncryption(enabled: Boolean, password: String) {
        if (enabled && password.length < 4) {
            _messages.tryEmit("Encryption password must be at least 4 characters")
            return
        }
        prefs.encryptionEnabled = enabled
        if (password.isNotBlank()) {
            prefs.encryptionPassword = password
        }
        _uiState.update {
            it.copy(
                encryptionEnabled = enabled,
                hasEncryptionPassword = prefs.encryptionPassword.isNotBlank()
            )
        }
        _messages.tryEmit(if (enabled) "AES-256-GCM encryption enabled for new uploads" else "Encryption disabled")
    }

    fun saveCredentials(apiIdText: String, apiHash: String, channel: String) {
        val id = apiIdText.trim().toIntOrNull() ?: 0
        if (id <= 0 || apiHash.trim().length < 16) {
            _messages.tryEmit("Invalid api_id or api_hash")
            return
        }
        telegram.updateCredentialsAndRestart(id, apiHash.trim(), prefs.phoneNumber, channel.trim())
        refresh()
        _messages.tryEmit("Credentials updated. Reconnecting...")
    }

    fun loadAvailableChannels() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingChannels = true) }
            runCatching {
                val ready = telegram.awaitReady(timeoutMs = 20_000L)
                if (!ready) throw IllegalStateException("Telegram is not connected")
                telegram.listAvailableChannels()
            }.onSuccess { list ->
                _uiState.update { it.copy(availableChannels = list, isLoadingChannels = false) }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingChannels = false) }
                _messages.tryEmit("Could not load channels: ${err.message ?: "Error"}")
            }
        }
    }

    fun selectChannel(option: ChannelOption) {
        viewModelScope.launch {
            prefs.channelId = option.chatId
            prefs.channelTitle = option.title
            prefs.configuredChannel = option.title
            prefs.hasInitialSyncCompleted = false
            dao.deleteAllDone()
            refresh()
            _messages.tryEmit("Switched to \"${option.title}\". Restoring files...")
            resyncAllFromTelegram()
        }
    }

    fun resyncAllFromTelegram() {
        if (_uiState.value.isResyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isResyncing = true) }
            runCatching {
                val ready = telegram.awaitReady(timeoutMs = 25_000L)
                if (!ready) throw IllegalStateException("Telegram is not connected")
                val (remoteFiles, _) = telegram.scanChannelHistory(maxMessages = 5000)
                val existingIds = dao.getAllMessageIds().toHashSet()
                val newFiles = remoteFiles.filter { it.messageId !in existingIds }
                if (newFiles.isNotEmpty()) {
                    dao.insertAll(newFiles)
                }
                prefs.hasInitialSyncCompleted = true
                refresh()
                _messages.tryEmit("Found ${remoteFiles.size} file(s) in \"${prefs.channelTitle}\"")
            }.onFailure { err ->
                _messages.tryEmit("Resync failed: ${err.message ?: "Error"}")
            }
            _uiState.update { it.copy(isResyncing = false) }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                FileUtils.clearAppCache(app)
            }
            refresh()
            _messages.tryEmit("App cache cleared")
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            app.cancelPeriodicBackup()
            telegram.logout()
            dao.deleteAll()
            onLoggedOut()
        }
    }
}
