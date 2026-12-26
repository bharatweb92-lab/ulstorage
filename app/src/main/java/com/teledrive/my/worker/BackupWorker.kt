package com.teledrive.my.worker

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.service.Notifications
import com.teledrive.my.telegram.LoginPhase
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Periodic (15 min) auto-backup worker.
 *
 * Scans the user-selected SAF folder, skips anything already present in Room
 * (same name + size) or already queued, and uploads new files to Telegram.
 * Honours the WiFi-only setting through WorkManager network constraints.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MyTeleDriveApp ?: return Result.failure()
        val settings = app.settings.current
        if (!settings.autoBackupEnabled || settings.backupFolderUri.isBlank()) {
            return Result.success()
        }
        if (app.telegram.loginState.value.phase != LoginPhase.READY) {
            Log.d(TAG, "Backup skipped: Telegram not logged in")
            return Result.success()
        }

        // Best-effort foreground notification while backing up. On Android 12+
        // WorkManager may refuse this for periodic work; uploads still run.
        runCatching {
            setForegroundAsync(createForegroundInfo(applicationContext)).get(10, TimeUnit.SECONDS)
        }

        return try {
            val enqueued = withTimeoutOrNull(WORK_TIMEOUT_MS) {
                BackupScanner.scanOnce(
                    context = applicationContext,
                    dao = app.database.fileDao(),
                    settings = app.settings,
                    uploadManager = app.uploadManager,
                    awaitUploads = true
                )
            }
            Log.d(TAG, "Backup scan finished (enqueued=${enqueued ?: -1})")
            Result.success()
        } catch (t: Throwable) {
            Log.e(TAG, "Backup work failed", t)
            Result.retry()
        }
    }

    private fun createForegroundInfo(context: Context): ForegroundInfo {
        val notification = Notifications.uploadNotification(
            context = context,
            title = "MyTeleDrive auto-backup",
            text = "Checking your backup folder…",
            progressPercent = 0,
            indeterminate = true
        )
        return ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val TAG = "BackupWorker"
        private const val FOREGROUND_NOTIFICATION_ID = 1007
        private const val WORK_TIMEOUT_MS = 9L * 60L * 1000L
    }
}

/** Scans the auto-backup folder and enqueues new files. Used by the worker and on app open. */
object BackupScanner {

    private const val MAX_DEPTH = 4
    private const val MAX_ENTRIES = 10_000

    suspend fun scanOnce(
        context: Context,
        dao: com.teledrive.my.data.FileDao,
        settings: com.teledrive.my.data.SettingsStore,
        uploadManager: com.teledrive.my.telegram.UploadManager,
        awaitUploads: Boolean = false
    ): Int {
        val treeUriString = settings.current.backupFolderUri
        if (treeUriString.isBlank()) return 0
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return 0
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return 0
        if (!root.canRead()) return 0

        val files = mutableListOf<DocumentFile>()
        walk(root, depth = 0, counter = intArrayOf(0), out = files)

        val fresh = mutableListOf<Uri>()
        for (file in files) {
            val name = file.name ?: continue
            val size = file.length()
            if (size <= 0L) continue
            if (IGNORED_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }) continue
            if (dao.existsDoneByNameAndSize(name, size)) continue
            val alreadyQueued = uploadManager.jobs.value.any {
                it.isActive && it.fileName == name && it.fileSize == size
            }
            if (alreadyQueued) continue
            fresh.add(file.uri)
        }

        settings.markBackupScannedAt(System.currentTimeMillis())

        if (fresh.isNotEmpty()) {
            if (awaitUploads) {
                uploadManager.enqueueUrisAndAwait(fresh, fromBackup = true)
            } else {
                uploadManager.enqueueUris(fresh, fromBackup = true, startService = true)
            }
        }
        return fresh.size
    }

    private fun walk(dir: DocumentFile, depth: Int, counter: IntArray, out: MutableList<DocumentFile>) {
        if (depth > MAX_DEPTH) return
        val children = runCatching { dir.listFiles().toList() }.getOrDefault(emptyList())
        for (child in children) {
            counter[0]++
            if (counter[0] > MAX_ENTRIES) return
            when {
                child.isFile -> out.add(child)
                child.isDirectory -> walk(child, depth + 1, counter, out)
            }
        }
    }

    private val IGNORED_SUFFIXES = listOf(".tmp", ".part", ".crdownload", ".download", ".pending")
}

/** Schedules/cancels the periodic backup work from settings changes. */
object BackupScheduler {
    private const val UNIQUE_WORK_NAME = "myteledrive-auto-backup"

    fun schedule(context: Context) {
        val settingsStore = (context.applicationContext as MyTeleDriveApp).settings
        val wifiOnly = settingsStore.current.wifiOnly
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(false)
            .build()
        val request = PeriodicWorkRequestBuilder<BackupWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, androidx.work.ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
