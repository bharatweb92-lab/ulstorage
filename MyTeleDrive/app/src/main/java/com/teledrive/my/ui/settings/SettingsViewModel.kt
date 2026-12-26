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
    val isResyncing: Boolean = false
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
            _uiState.value = SettingsUiState(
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
                hasEncryptionPassword = prefs.encryptionPassword.isNotBlank()
            )
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.wifiOnly = enabled
        _uiState.update { it.copy(wifiOnly = enabled) }
        if (prefs.autoBackupEnabled) {
            app.schedulePeriodicBackup()
        }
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
