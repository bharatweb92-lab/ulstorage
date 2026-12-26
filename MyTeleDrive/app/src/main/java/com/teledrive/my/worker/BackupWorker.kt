package com.teledrive.my.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.teledrive.my.MyTeleDriveApp

/**
 * Periodically scans the user-selected SAF folder (every 15 min & on app open)
 * and queues any new files for background upload.
 */
class BackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as MyTeleDriveApp
        val prefs = app.prefs
        val db = app.database.fileDao()

        if (!prefs.autoBackupEnabled || !prefs.isLoggedIn) return Result.success()
        val folderUriStr = prefs.backupFolderUri ?: return Result.success()

        // Double-check WiFi-Only constraint at runtime (helpful when triggered on app open)
        if (prefs.wifiOnly && !isOnWifi(applicationContext)) {
            return Result.success()
        }

        val treeUri = runCatching { Uri.parse(folderUriStr) }.getOrNull() ?: return Result.success()
        val folder = DocumentFile.fromTreeUri(applicationContext, treeUri) ?: return Result.success()
        if (!folder.canRead()) return Result.success()

        val files = folder.listFiles()
        var queued = 0

        for (doc in files) {
            if (!doc.isFile || !doc.canRead()) continue
            val name = doc.name ?: continue
            // Skip hidden/temp files
            if (name.startsWith(".") || name.endsWith(".tmp") || name.endsWith(".part")) continue
            val size = doc.length()
            if (size <= 0L) continue
            val modified = doc.lastModified()
            val fingerprint = "$name|$size|$modified"

            if (prefs.isFingerprintBackedUp(fingerprint)) continue
            val alreadyInDb = db.countByNameAndSize(name, size) > 0
            if (alreadyInDb) {
                prefs.markFingerprintBackedUp(fingerprint)
                continue
            }

            UploadWorker.enqueueFromUri(
                context = applicationContext,
                uri = doc.uri,
                displayName = name,
                isAutoBackup = true,
                fingerprint = fingerprint
            )
            queued++
        }

        if (queued > 0) {
            prefs.lastBackupTime = System.currentTimeMillis()
        }
        return Result.success()
    }

    private fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    companion object {
        const val PERIODIC_WORK_NAME = "myteledrive_auto_backup"
    }
}
