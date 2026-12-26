package com.teledrive.my.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.CryptoHelper
import com.teledrive.my.data.FileStatus
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.FullBackupScanner
import com.teledrive.my.data.TeleFile
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Uploads one file sequentially to the private Telegram channel via TDLib.
 * Supports folder tags ([folder:DCIM/Camera]) that survive app reinstalls,
 * AES-256-GCM encryption, FloodWait auto-retry, and Pause checks for Full Backup.
 */
class UploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val name = inputData.getString(KEY_DISPLAY_NAME) ?: "file"
        return createForegroundInfo(name, 0, "Preparing upload...")
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as MyTeleDriveApp
        val db = app.database.fileDao()
        val prefs = app.prefs
        val telegram = app.telegramClient

        val existingRowId = inputData.getLong(KEY_DB_ROW_ID, 0L)
        val cachedPath = inputData.getString(KEY_LOCAL_PATH)
        val sourceUriString = inputData.getString(KEY_SOURCE_URI)
        val requestedName = inputData.getString(KEY_DISPLAY_NAME)
        val fingerprint = inputData.getString(KEY_BACKUP_FINGERPRINT)
        val isAutoBackup = inputData.getBoolean(KEY_IS_AUTO_BACKUP, false)
        val folderName = inputData.getString(KEY_FOLDER_NAME).orEmpty()

        // Respect Pause state for background auto-backup jobs
        if (isAutoBackup && prefs.fullBackupPaused) {
            return Result.success()
        }

        var copiedTempFile: File? = null
        var encryptedTempFile: File? = null
        var rowId = existingRowId

        try {
            // 1. Resolve local readable file
            val sourceFile: File
            val displayName: String
            val mimeType: String
            if (!cachedPath.isNullOrBlank() && File(cachedPath).exists()) {
                sourceFile = File(cachedPath)
                displayName = requestedName ?: sourceFile.name
                mimeType = FileUtils.guessMimeTypeFromName(displayName)
            } else if (!sourceUriString.isNullOrBlank()) {
                val uri = Uri.parse(sourceUriString)
                val info = FileUtils.copyUriToCache(applicationContext, uri, requestedName)
                copiedTempFile = info.file
                sourceFile = info.file
                displayName = info.displayName
                mimeType = info.mimeType
            } else {
                return Result.failure(Data.Builder().putString(KEY_ERROR, "Missing source file").build())
            }

            // 2. Skip duplicates in auto-backup mode
            if (isAutoBackup) {
                if (!fingerprint.isNullOrBlank() && prefs.isFingerprintBackedUp(fingerprint)) {
                    cleanup(copiedTempFile, null)
                    return Result.success()
                }
                val dupCount = db.countByNameAndSize(displayName, sourceFile.length())
                if (dupCount > 0) {
                    if (!fingerprint.isNullOrBlank()) prefs.markFingerprintBackedUp(fingerprint)
                    cleanup(copiedTempFile, null)
                    return Result.success()
                }
            }

            // 3. Optional AES-256-GCM encryption
            val shouldEncrypt = prefs.encryptionEnabled && prefs.encryptionPassword.isNotBlank()
            val fileToUpload: File
            val finalFileName: String
            if (shouldEncrypt) {
                finalFileName = if (displayName.endsWith(".enc", ignoreCase = true)) displayName else "$displayName.enc"
                val encDir = File(applicationContext.cacheDir, "encrypted").apply { mkdirs() }
                val encFile = File(encDir, finalFileName)
                setForeground(createForegroundInfo(displayName, -1, "Encrypting (AES-256-GCM)..."))
                CryptoHelper.encryptFile(sourceFile, encFile, prefs.encryptionPassword)
                encryptedTempFile = encFile
                fileToUpload = encFile
            } else {
                finalFileName = displayName
                fileToUpload = sourceFile
            }

            // 4. Insert / update Room row as UPLOADING
            if (rowId == 0L) {
                rowId = db.insert(
                    TeleFile(
                        fileName = finalFileName,
                        fileSize = fileToUpload.length(),
                        mimeType = if (shouldEncrypt) "application/octet-stream" else mimeType,
                        uploadDate = System.currentTimeMillis(),
                        localPath = sourceFile.absolutePath,
                        status = FileStatus.UPLOADING,
                        isEncrypted = shouldEncrypt,
                        folderName = folderName
                    )
                )
            } else {
                db.updateStatus(rowId, FileStatus.UPLOADING)
            }

            val folderLabel = if (folderName.isNotBlank()) " • $folderName" else ""
            setForeground(createForegroundInfo(finalFileName, 0, "Connecting to Telegram$folderLabel..."))
            setProgressAsync(
                Data.Builder()
                    .putLong(KEY_DB_ROW_ID, rowId)
                    .putString(KEY_DISPLAY_NAME, finalFileName)
                    .putInt(KEY_PROGRESS, 0)
                    .putString(KEY_STATUS_TEXT, "Connecting...")
                    .putBoolean(KEY_IS_AUTO_BACKUP, isAutoBackup)
                    .build()
            )

            // 5. Ensure TDLib is logged in and ready
            val ready = telegram.awaitReady(timeoutMs = 45_000L)
            if (!ready) {
                db.updateStatus(rowId, FileStatus.FAILED)
                val msg = "Please login to Adrive first"
                NotificationHelper.notifyUploadFailed(applicationContext, finalFileName, msg)
                return Result.failure(Data.Builder().putString(KEY_ERROR, msg).build())
            }

            // Build caption preserving original phone folder tag across reinstalls
            val folderTag = FullBackupScanner.formatFolderTag(folderName)
            val caption = buildString {
                if (folderTag.isNotBlank()) append(folderTag)
                if (isAutoBackup) {
                    if (isNotEmpty()) append(" ")
                    append("Auto-backup · $finalFileName")
                }
            }

            // 6. Upload with live progress + FloodWait countdown
            var lastReportedPct = -1
            val uploaded = telegram.uploadFile(
                file = fileToUpload,
                caption = caption,
                onProgress = { sentBytes, totalBytes, pct ->
                    if (pct != lastReportedPct || pct == 100) {
                        lastReportedPct = pct
                        val sub = "${FileUtils.formatSize(sentBytes)} / ${FileUtils.formatSize(totalBytes)} ($pct%)$folderLabel"
                        setForegroundAsync(createForegroundInfo(finalFileName, pct, sub))
                        setProgressAsync(
                            Data.Builder()
                                .putLong(KEY_DB_ROW_ID, rowId)
                                .putString(KEY_DISPLAY_NAME, finalFileName)
                                .putInt(KEY_PROGRESS, pct)
                                .putLong(KEY_UPLOADED_BYTES, sentBytes)
                                .putLong(KEY_TOTAL_BYTES, totalBytes)
                                .putString(KEY_STATUS_TEXT, sub)
                                .putBoolean(KEY_IS_AUTO_BACKUP, isAutoBackup)
                                .build()
                        )
                    }
                },
                onFloodWait = { secondsLeft ->
                    val status = "Telegram rate limit — retrying in ${secondsLeft}s"
                    setForegroundAsync(createForegroundInfo(finalFileName, -1, status))
                    setProgressAsync(
                        Data.Builder()
                            .putLong(KEY_DB_ROW_ID, rowId)
                            .putString(KEY_DISPLAY_NAME, finalFileName)
                            .putInt(KEY_PROGRESS, lastReportedPct.coerceAtLeast(0))
                            .putLong(KEY_FLOOD_WAIT_SECONDS, secondsLeft)
                            .putString(KEY_STATUS_TEXT, status)
                            .putBoolean(KEY_IS_AUTO_BACKUP, isAutoBackup)
                            .build()
                    )
                }
            )

            // 7. Mark DONE in Room DB
            db.markDone(
                id = rowId,
                messageId = uploaded.messageId,
                fileId = uploaded.remoteFileId,
                status = FileStatus.DONE,
                uploadDate = uploaded.uploadDateMillis,
                folderName = folderName
            )
            if (!fingerprint.isNullOrBlank()) {
                prefs.markFingerprintBackedUp(fingerprint)
            }
            if (isAutoBackup) {
                prefs.lastBackupTime = System.currentTimeMillis()
            }

            // Quietly notify for individual manual uploads (skip spamming 500 notifications on full backup)
            if (!isAutoBackup) {
                NotificationHelper.notifyUploadComplete(applicationContext, finalFileName)
            }
            cleanup(copiedTempFile, encryptedTempFile)
            return Result.success()
        } catch (e: CancellationException) {
            if (rowId > 0L) db.updateStatus(rowId, FileStatus.FAILED)
            throw e
        } catch (e: Exception) {
            if (rowId > 0L) db.updateStatus(rowId, FileStatus.FAILED)
            val errMsg = e.message ?: "Upload failed"
            if (!isAutoBackup) {
                NotificationHelper.notifyUploadFailed(
                    applicationContext,
                    requestedName ?: "file",
                    errMsg
                )
            }
            cleanup(null, encryptedTempFile)
            return Result.failure(Data.Builder().putString(KEY_ERROR, errMsg).build())
        }
    }

    private fun createForegroundInfo(fileName: String, progress: Int, subText: String): ForegroundInfo {
        val notification = NotificationHelper.buildUploadProgressNotification(
            applicationContext,
            fileName,
            progress,
            subText
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NotificationHelper.NOTIF_UPLOAD_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NotificationHelper.NOTIF_UPLOAD_PROGRESS, notification)
        }
    }

    private fun cleanup(copied: File?, encrypted: File?) {
        runCatching {
            copied?.let { f ->
                f.delete()
                f.parentFile?.takeIf { it.name != "uploads" && it.list().isNullOrEmpty() }?.delete()
            }
        }
        runCatching { encrypted?.delete() }
    }

    companion object {
        const val UPLOAD_QUEUE_NAME = "myteledrive_upload_queue"
        const val TAG_UPLOAD = "upload_task"
        const val TAG_BACKUP_UPLOAD = "backup_upload_task"

        const val KEY_DB_ROW_ID = "db_row_id"
        const val KEY_LOCAL_PATH = "local_path"
        const val KEY_SOURCE_URI = "source_uri"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_BACKUP_FINGERPRINT = "backup_fingerprint"
        const val KEY_IS_AUTO_BACKUP = "is_auto_backup"
        const val KEY_FOLDER_NAME = "folder_name"
        const val KEY_PROGRESS = "progress"
        const val KEY_UPLOADED_BYTES = "uploaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_FLOOD_WAIT_SECONDS = "flood_wait_seconds"
        const val KEY_STATUS_TEXT = "status_text"
        const val KEY_ERROR = "error"

        fun enqueueFromLocalFile(
            context: Context,
            file: File,
            displayName: String = file.name,
            dbRowId: Long = 0L,
            isAutoBackup: Boolean = false,
            fingerprint: String? = null,
            folderName: String = ""
        ) {
            val data = Data.Builder()
                .putString(KEY_LOCAL_PATH, file.absolutePath)
                .putString(KEY_DISPLAY_NAME, displayName)
                .putLong(KEY_DB_ROW_ID, dbRowId)
                .putBoolean(KEY_IS_AUTO_BACKUP, isAutoBackup)
                .putString(KEY_FOLDER_NAME, folderName)
                .apply {
                    if (!fingerprint.isNullOrBlank()) putString(KEY_BACKUP_FINGERPRINT, fingerprint)
                }
                .build()
            enqueue(context, data, isAutoBackup)
        }

        fun enqueueFromUri(
            context: Context,
            uri: Uri,
            displayName: String? = null,
            isAutoBackup: Boolean = false,
            fingerprint: String? = null,
            folderName: String = ""
        ) {
            val data = Data.Builder()
                .putString(KEY_SOURCE_URI, uri.toString())
                .putBoolean(KEY_IS_AUTO_BACKUP, isAutoBackup)
                .putString(KEY_FOLDER_NAME, folderName)
                .apply {
                    if (!displayName.isNullOrBlank()) putString(KEY_DISPLAY_NAME, displayName)
                    if (!fingerprint.isNullOrBlank()) putString(KEY_BACKUP_FINGERPRINT, fingerprint)
                }
                .build()
            enqueue(context, data, isAutoBackup)
        }

        fun cancelPendingBackups(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG_BACKUP_UPLOAD)
        }

        private fun enqueue(context: Context, data: Data, isBackup: Boolean) {
            val builder = OneTimeWorkRequestBuilder<UploadWorker>()
                .setInputData(data)
                .addTag(TAG_UPLOAD)
            if (isBackup) {
                builder.addTag(TAG_BACKUP_UPLOAD)
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                UPLOAD_QUEUE_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                builder.build()
            )
        }
    }
}
