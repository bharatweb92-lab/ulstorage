package com.teledrive.my.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.Coil
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.SettingsStore
import com.teledrive.my.data.TeleFile
import com.teledrive.my.service.Notifications
import com.teledrive.my.telegram.UploadManager
import com.teledrive.my.worker.BackupScanner
import com.teledrive.my.worker.BackupScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ------------------------------------------------------------------- login

class LoginViewModel(private val app: MyTeleDriveApp) : ViewModel() {

    val settings = app.settings.settings
    val loginState = app.telegram.loginState

    fun saveCredentials(apiIdText: String, apiHash: String, phone: String, channelRef: String) {
        val apiId = apiIdText.trim().toIntOrNull() ?: 0
        app.settings.saveApiCredentials(apiId, apiHash, phone, channelRef)
        app.telegram.restartWithCurrentSettings()
    }

    fun submitPhone(phone: String) = app.telegram.submitPhoneNumber(phone)
    fun submitCode(code: String) = app.telegram.submitCode(code)
    fun submitPassword(password: String) = app.telegram.submitPassword(password)
    fun resendCode() = app.telegram.resendCode()
    fun retryConnection() = app.telegram.restartWithCurrentSettings()
}

// -------------------------------------------------------------------- home

data class DownloadUiState(
    val progress: Float = -1f,
    val error: String? = null
)

class HomeViewModel(private val app: MyTeleDriveApp) : ViewModel() {

    private val dao = app.database.fileDao()
    val settings = app.settings.settings
    val jobs = app.uploadManager.jobs

    val files: StateFlow<List<TeleFile>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val searchQuery = MutableStateFlow("")

    val filteredFiles: StateFlow<List<TeleFile>> = combine(files, searchQuery) { list, query ->
        if (query.isBlank()) list
        else list.filter { it.fileName.contains(query.trim(), ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val refreshing = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    private val _downloads = MutableStateFlow<Map<Long, DownloadUiState>>(emptyMap())
    val downloads: StateFlow<Map<Long, DownloadUiState>> = _downloads

    fun setQuery(query: String) {
        searchQuery.value = query
    }

    fun clearMessage() {
        message.value = null
    }

    fun refresh() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            try {
                app.telegram.scanHistory()
            } catch (t: Throwable) {
                message.value = app.telegram.humanError(t)
            } finally {
                refreshing.value = false
            }
        }
    }

    /** Runs a backup-folder scan when the home screen opens (throttled to 15 min). */
    fun scanBackupOnOpen() {
        val s = app.settings.current
        if (!s.autoBackupEnabled || s.backupFolderUri.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - s.lastBackupScanAt < 15 * 60 * 1000L) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                BackupScanner.scanOnce(app, dao, app.settings, app.uploadManager, awaitUploads = false)
            }
        }
    }

    fun enqueueUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        app.uploadManager.enqueueUris(uris)
    }

    fun retryJob(jobId: String) = app.uploadManager.retryJob(jobId)
    fun dismissJob(jobId: String) = app.uploadManager.dismissJob(jobId)
    fun clearFinishedJobs() = app.uploadManager.clearFinishedJobs()

    fun download(file: TeleFile, onComplete: (() -> Unit)? = null) {
        if (_downloads.value.containsKey(file.id)) return
        _downloads.update { it + (file.id to DownloadUiState()) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tdFile = app.telegram.downloadMessageFile(file.messageId) { done, total ->
                    _downloads.update {
                        it + (file.id to DownloadUiState(progress = if (total > 0) done.toFloat() / total else -1f))
                    }
                }
                val source = File(tdFile.local.path)
                val savedRef = saveToDownloads(source, file.fileName, file.mimeType)
                dao.setLocalPath(file.id, savedRef)
                _downloads.update { it + (file.id to DownloadUiState(progress = 1f)) }
                val manager = app.getSystemService(android.app.NotificationManager::class.java)
                manager?.notify(
                    (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                    Notifications.downloadDoneNotification(app, file.fileName)
                )
                delay(1_200)
                onComplete?.invoke()
            } catch (t: Throwable) {
                _downloads.update {
                    it + (file.id to DownloadUiState(error = app.telegram.humanError(t)))
                }
                message.value = "Download failed: ${app.telegram.humanError(t)}"
                delay(3_000)
            } finally {
                _downloads.update { it - file.id }
            }
        }
    }

    fun delete(file: TeleFile) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.telegram.deleteMessage(file.messageId)
            } catch (t: Throwable) {
                message.value = "Delete failed: ${app.telegram.humanError(t)}"
            }
        }
    }

    /**
     * Copies a downloaded TDLib file into the public Downloads/MyTeleDrive
     * folder and returns a reference (content:// URI on modern Android, or an
     * absolute file path on older versions) stored in Room as localPath.
     */
    private fun saveToDownloads(source: File, displayName: String, mimeType: String): String {
        val safeName = UploadManager.sanitizeFileName(displayName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = app.contentResolver
            val values = android.content.ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/MyTeleDrive"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create file in Downloads.")
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("Could not write downloaded file.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri.toString()
        }

        @Suppress("DEPRECATION")
        val dir = File(
            app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            "MyTeleDrive"
        ).apply { mkdirs() }
        val dest = File(dir, safeName)
        source.copyTo(dest, overwrite = true)
        android.media.MediaScannerConnection.scanFile(app, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
        return dest.absolutePath
    }

    companion object {
        /** Builds a share intent for a file that has a local copy, or null. */
        fun shareIntentFor(context: Context, file: TeleFile): Intent? {
            val ref = file.localPath ?: return null
            val uri: Uri = if (ref.startsWith("content://")) {
                Uri.parse(ref)
            } else {
                val f = File(ref)
                if (!f.exists()) return null
                androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    f
                )
            }
            return Intent(Intent.ACTION_SEND).apply {
                type = file.mimeType.ifBlank { "application/octet-stream" }
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}

// ---------------------------------------------------------------- settings

class SettingsViewModel(private val app: MyTeleDriveApp) : ViewModel() {

    val settings = app.settings.settings
    val logoutBusy = MutableStateFlow(false)
    val resetBusy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes

    init {
        refreshCacheSize()
    }

    fun clearMessage() {
        message.value = null
    }

    fun setWifiOnly(enabled: Boolean) {
        app.settings.setWifiOnly(enabled)
        if (app.settings.current.autoBackupEnabled) BackupScheduler.schedule(app)
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        app.settings.setAutoBackupEnabled(enabled)
        if (enabled && app.settings.current.backupFolderUri.isNotBlank()) {
            BackupScheduler.schedule(app)
        } else {
            BackupScheduler.cancel(app)
        }
    }

    fun setBackupFolder(uriString: String) {
        app.settings.setBackupFolder(uriString)
        if (app.settings.current.autoBackupEnabled && uriString.isNotBlank()) {
            BackupScheduler.schedule(app)
        }
    }

    fun clearBackupFolder() {
        app.settings.setBackupFolder("")
        BackupScheduler.cancel(app)
    }

    fun updateChannelRef(newRef: String) {
        val s = app.settings.current
        // saveApiCredentials also clears the resolved channel pointers.
        app.settings.saveApiCredentials(s.apiId, s.apiHash, s.phoneNumber, newRef)
        app.telegram.restartWithCurrentSettings()
        message.value = "Channel updated. Reconnecting to Telegram…"
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                app.cacheDir.deleteRecursively()
                app.externalCacheDir?.deleteRecursively()
                withContext(Dispatchers.Main) {
                    runCatching {
                        Coil.imageLoader(app).memoryCache?.clear()
                        Coil.imageLoader(app).diskCache?.clear()
                    }
                }
            }
            refreshCacheSize()
            message.value = "Cache cleared."
        }
    }

    fun logout() {
        if (logoutBusy.value) return
        logoutBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.telegram.logout()
            } catch (t: Throwable) {
                message.value = "Logout failed: ${app.telegram.humanError(t)}"
            } finally {
                logoutBusy.value = false
            }
        }
    }

    /** Wipes credentials + session + local index, back to first-run setup. */
    fun resetAllCredentials() {
        if (resetBusy.value) return
        resetBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.telegram.logout()
                File(app.filesDir, "tdlib").deleteRecursively()
                File(app.filesDir, "tdlib-files").deleteRecursively()
                app.settings.clearAllCredentials()
            } catch (t: Throwable) {
                message.value = "Reset failed: ${t.message}"
            } finally {
                resetBusy.value = false
            }
        }
    }

    private fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            _cacheSizeBytes.value = folderSize(app.cacheDir) + (app.externalCacheDir?.let { folderSize(it) } ?: 0L)
        }
    }

    private fun folderSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
