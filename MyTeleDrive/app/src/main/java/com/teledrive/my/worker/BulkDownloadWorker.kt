package com.teledrive.my.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.BulkDownloadCategory
import com.teledrive.my.data.CryptoHelper
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.TeleFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One-tap "Download All" worker (Adrive v2.1.0).
 *
 * Downloads every DONE backup file matching the requested [BulkDownloadCategory]
 * from the private Telegram channel and saves it to a separate phone folder:
 *   Photos    -> Pictures/Adrive   (visible in Gallery)
 *   Videos    -> Movies/Adrive     (visible in Gallery)
 *   Audio     -> Music/Adrive
 *   Docs/PDFs -> Documents/Adrive
 *   ZIP/APK   -> Download/Adrive
 * Original backup folders (e.g. DCIM/Camera, WhatsApp/WhatsApp Images) are kept
 * as sub-folders. Files already present on the phone (same name + size in the
 * destination folder) are skipped, so tapping Download All again is fast.
 * One bad file never stops the batch — it is counted as failed and the rest continue.
 */
class BulkDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val label = inputData.getString(KEY_LABEL) ?: "All files"
        return createForegroundInfo("Download All — $label", 0, "Preparing...")
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as MyTeleDriveApp
        val dao = app.database.fileDao()
        val prefs = app.prefs
        val telegram = app.telegramClient
        val ctx = applicationContext

        val category = BulkDownloadCategory.fromName(inputData.getString(KEY_CATEGORY))
        val label = category.label

        try {
            val ready = telegram.awaitReady(timeoutMs = 45_000L)
            if (!ready) {
                NotificationHelper.cancelBulkDownloadProgress(ctx)
                return Result.failure(
                    Data.Builder().putString(KEY_ERROR, "Telegram is not connected").build()
                )
            }

            // Snapshot of the whole backup, filtered to the requested bucket.
            val targets = withContext(Dispatchers.IO) { dao.getAllDone() }
                .filter { file ->
                    category.matches(FileUtils.categorize(file.fileName, file.mimeType))
                }

            if (targets.isEmpty()) {
                setProgressAndForeground(label, 100, "No files to download", 0, 0, 0L, 0L)
                return Result.success(
                    Data.Builder()
                        .putInt(KEY_DOWNLOADED_COUNT, 0)
                        .putInt(KEY_SKIPPED_COUNT, 0)
                        .putInt(KEY_FAILED_COUNT, 0)
                        .putInt(KEY_TOTAL_COUNT, 0)
                        .build()
                )
            }

            val totalCount = targets.size
            val totalBytes = targets.sumOf { it.fileSize }.coerceAtLeast(1L)
            var processedBytes = 0L
            var downloaded = 0
            var skipped = 0
            var failed = 0
            var firstError: String? = null
            var lastReportedPct = -1
            var lastSavedIn = category.defaultRelativePath

            setForeground(createForegroundInfo("Download All — $label", 0, "Starting 0/$totalCount files..."))

            for ((index, file) in targets.withIndex()) {
                currentCoroutineContext().ensureActive()
                val fileNumber = index + 1
                val displayName = outputFileName(file)
                val relativePath = FileUtils.bulkRelativePath(file.fileName, file.mimeType, file.folderName)
                lastSavedIn = relativePath
                val isEncrypted = file.isEncrypted || CryptoHelper.isEncryptedFileName(file.fileName)

                // Overall header shown at the start of every file (forced update)
                lastReportedPct = reportProgress(
                    label = label,
                    percent = ((processedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100),
                    doneCount = index,
                    totalCount = totalCount,
                    doneBytes = processedBytes,
                    totalBytes = totalBytes,
                    currentName = displayName,
                    force = true
                )

                try {
                    // --- Fast path: non-encrypted file already on the phone -> skip network entirely
                    if (!isEncrypted && withContext(Dispatchers.IO) {
                            FileUtils.existsInPhoneStorage(ctx, relativePath, displayName, file.fileSize)
                        }
                    ) {
                        skipped++
                        processedBytes += file.fileSize
                        continue
                    }

                    // --- Download from Telegram (TDLib cache hit = instant)
                    val bytesBeforeThisFile = processedBytes
                    val downloadedFile = telegram.downloadFile(
                        remoteFileId = file.fileId,
                        messageId = file.messageId,
                        priority = PRIORITY,
                        onProgress = { got, _, _ ->
                            val overall = ((bytesBeforeThisFile + got) * 100L / totalBytes)
                                .toInt().coerceIn(0, 100)
                            if (overall != lastReportedPct) {
                                lastReportedPct = overall
                                // Fire-and-forget progress: called from TDLib progress callback
                                setProgressAsync(
                                    bulkProgressData(
                                        label, overall, fileNumber - 1, totalCount,
                                        bytesBeforeThisFile + got, totalBytes, displayName
                                    )
                                )
                                setForegroundAsync(
                                    createForegroundInfo(
                                        "Download All — $label", overall,
                                        "$fileNumber/$totalCount • ${FileUtils.formatSize(bytesBeforeThisFile + got)} / ${FileUtils.formatSize(totalBytes)} • $displayName"
                                    )
                                )
                            }
                        }
                    )
                    currentCoroutineContext().ensureActive()
                    dao.updateLocalPath(file.id, downloadedFile.absolutePath)

                    // --- Decrypt if needed, then save into the categorized folder
                    val (sourceToSave, saveName, saveMime) = decryptIfNeeded(ctx, downloadedFile, file, displayName)
                    try {
                        val decryptedSize = sourceToSave.length()
                        val alreadySaved = withContext(Dispatchers.IO) {
                            FileUtils.existsInPhoneStorage(ctx, relativePath, saveName, decryptedSize)
                        }
                        if (alreadySaved) {
                            skipped++
                        } else {
                            withContext(Dispatchers.IO) {
                                FileUtils.saveToFolder(ctx, sourceToSave, saveName, saveMime, relativePath)
                            }
                            downloaded++
                        }
                    } finally {
                        if (sourceToSave != downloadedFile) runCatching { sourceToSave.delete() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    if (firstError.isNullOrBlank()) firstError = e.message
                }
                processedBytes += file.fileSize
            }

            // Final 100% progress + completion notification
            reportProgress(
                label = label,
                percent = 100,
                doneCount = totalCount,
                totalCount = totalCount,
                doneBytes = totalBytes,
                totalBytes = totalBytes,
                currentName = "",
                force = true
            )
            NotificationHelper.notifyBulkDownloadComplete(
                ctx, label, downloaded, skipped, failed, lastSavedIn
            )

            val out = Data.Builder()
                .putInt(KEY_DOWNLOADED_COUNT, downloaded)
                .putInt(KEY_SKIPPED_COUNT, skipped)
                .putInt(KEY_FAILED_COUNT, failed)
                .putInt(KEY_TOTAL_COUNT, totalCount)
                .putString(KEY_SAVED_IN, lastSavedIn)
            if (!firstError.isNullOrBlank()) out.putString(KEY_ERROR, firstError)
            return Result.success(out.build())
        } catch (e: CancellationException) {
            NotificationHelper.cancelBulkDownloadProgress(ctx)
            throw e
        } catch (e: Exception) {
            NotificationHelper.cancelBulkDownloadProgress(ctx)
            return Result.failure(
                Data.Builder().putString(KEY_ERROR, e.message ?: "Download All failed").build()
            )
        }
    }

    /** Original (decrypted) file name to save on the phone, e.g. strips ".enc". */
    private fun outputFileName(file: TeleFile): String {
        val name = file.fileName.removeSuffix(".enc")
        return FileUtils.sanitizeFileName(name.ifBlank { "file_${file.messageId}" })
    }

    private data class PreparedFile(val source: File, val name: String, val mime: String)

    private suspend fun decryptIfNeeded(
        ctx: Context,
        downloadedFile: File,
        file: TeleFile,
        displayName: String
    ): PreparedFile {
        val isEncrypted = file.isEncrypted || CryptoHelper.isEncryptedFileName(file.fileName)
        if (!isEncrypted) {
            return PreparedFile(
                downloadedFile, displayName,
                file.mimeType.ifBlank { FileUtils.guessMimeTypeFromName(displayName) }
            )
        }
        val app = ctx as MyTeleDriveApp
        val pwd = app.prefs.encryptionPassword
        if (pwd.isBlank()) {
            throw IllegalStateException("Encrypted file — set your decryption password in Settings first")
        }
        val decDir = File(ctx.cacheDir, "bulk_decrypted").apply { mkdirs() }
        val outFile = File(decDir, "${file.id}_$displayName")
        withContext(Dispatchers.IO) { CryptoHelper.decryptFile(downloadedFile, outFile, pwd) }
        return PreparedFile(outFile, displayName, FileUtils.guessMimeTypeFromName(displayName))
    }

    private fun bulkProgressData(
        label: String,
        percent: Int,
        doneCount: Int,
        totalCount: Int,
        doneBytes: Long,
        totalBytes: Long,
        currentName: String
    ): Data {
        val status = buildString {
            append("$doneCount/$totalCount files • ")
            append("${FileUtils.formatSize(doneBytes)} / ${FileUtils.formatSize(totalBytes)}")
            if (currentName.isNotBlank()) append(" • $currentName")
        }
        return Data.Builder()
            .putString(KEY_DISPLAY_NAME, "Download All — $label")
            .putInt(KEY_PROGRESS, percent.coerceIn(0, 100))
            .putString(KEY_STATUS_TEXT, status)
            .putInt(KEY_DONE_COUNT, doneCount)
            .putInt(KEY_TOTAL_COUNT, totalCount)
            .putLong(KEY_DONE_BYTES, doneBytes)
            .putLong(KEY_TOTAL_BYTES, totalBytes)
            .build()
    }

    private suspend fun reportProgress(
        label: String,
        percent: Int,
        doneCount: Int,
        totalCount: Int,
        doneBytes: Long,
        totalBytes: Long,
        currentName: String,
        force: Boolean
    ): Int {
        val pct = percent.coerceIn(0, 100)
        setProgress(bulkProgressData(label, pct, doneCount, totalCount, doneBytes, totalBytes, currentName))
        val status = "${doneCount + if (currentName.isNotBlank()) 1 else 0}/$totalCount files • " +
            "${FileUtils.formatSize(doneBytes)} / ${FileUtils.formatSize(totalBytes)}" +
            if (currentName.isNotBlank()) " • $currentName" else ""
        setForeground(createForegroundInfo("Download All — $label", pct, status))
        return pct
    }

    private suspend fun setProgressAndForeground(
        label: String, percent: Int, status: String,
        done: Int, total: Int, doneBytes: Long, totalBytes: Long
    ) {
        setProgress(bulkProgressData(label, percent, done, total, doneBytes, totalBytes, ""))
        setForeground(createForegroundInfo("Download All — $label", percent, status))
    }

    private fun createForegroundInfo(title: String, progress: Int, subText: String): ForegroundInfo {
        val notification = NotificationHelper.buildBulkDownloadProgressNotification(
            applicationContext, title, subText, progress
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NotificationHelper.NOTIF_BULK_DOWNLOAD_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NotificationHelper.NOTIF_BULK_DOWNLOAD_PROGRESS, notification)
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "adrive_bulk_download_queue"
        const val TAG_BULK_DOWNLOAD = "bulk_download_task"

        const val KEY_CATEGORY = "bulk_category"
        const val KEY_LABEL = "bulk_label"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_PROGRESS = "progress"
        const val KEY_STATUS_TEXT = "status_text"
        const val KEY_DONE_COUNT = "done_count"
        const val KEY_TOTAL_COUNT = "total_count"
        const val KEY_DONE_BYTES = "done_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_DOWNLOADED_COUNT = "downloaded_count"
        const val KEY_SKIPPED_COUNT = "skipped_count"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_SAVED_IN = "saved_in"
        const val KEY_ERROR = "error"

        // Below the in-app viewer (32) and neighbor prefetch (16), above background prefetch (4)
        private const val PRIORITY = 12

        fun enqueue(context: Context, category: BulkDownloadCategory) {
            val data = Data.Builder()
                .putString(KEY_CATEGORY, category.name)
                .putString(KEY_LABEL, category.label)
                .build()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<BulkDownloadWorker>()
                .setInputData(data)
                .setConstraints(constraints)
                .addTag(TAG_BULK_DOWNLOAD)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
