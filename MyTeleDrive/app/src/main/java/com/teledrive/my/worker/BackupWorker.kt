package com.teledrive.my.worker

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.FullBackupScanner

/**
 * Supports both:
 *  1) Single SAF folder Auto-Backup
 *  2) Full-Phone Backup across all enabled folders (DCIM, Pictures, Movies, Download,
 *     Documents, Music, Recordings, WhatsApp Media, and optional custom folders).
 */
class BackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as MyTeleDriveApp
        val prefs = app.prefs
        val db = app.database.fileDao()

        if (!prefs.isLoggedIn || prefs.fullBackupPaused) return Result.success()
        if (prefs.wifiOnly && !isOnWifi(applicationContext)) return Result.success()
        if (prefs.chargingOnly && !isCharging(applicationContext)) return Result.success()

        var queued = 0

        // 1. Full-Phone Backup (when enabled & MANAGE_EXTERNAL_STORAGE granted)
        if (prefs.fullBackupEnabled && FullBackupScanner.hasAllFilesAccess()) {
            val scan = FullBackupScanner.scanPhone(prefs, db, includeAlreadyBackedUp = false)
            for (item in scan.items) {
                if (prefs.fullBackupPaused) break
                UploadWorker.enqueueFromLocalFile(
                    context = applicationContext,
                    file = item.file,
                    displayName = item.file.name,
                    isAutoBackup = true,
                    fingerprint = item.fingerprint,
                    folderName = item.relativeFolder
                )
                queued++
            }
        }

        // 2. Single SAF folder backup (if also enabled)
        if (prefs.autoBackupEnabled) {
            val folderUriStr = prefs.backupFolderUri
            val treeUri = folderUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val folder = treeUri?.let { DocumentFile.fromTreeUri(applicationContext, it) }
            if (folder != null && folder.canRead()) {
                val label = prefs.backupFolderName.ifBlank { "Backup" }
                for (doc in folder.listFiles()) {
                    if (!doc.isFile || !doc.canRead()) continue
                    val name = doc.name ?: continue
                    if (name.startsWith(".") || name.endsWith(".tmp") || name.endsWith(".part")) continue
                    val size = doc.length()
                    if (size <= 0L) continue
                    val modified = doc.lastModified()
                    val fingerprint = "$label/$name|$size|$modified"

                    if (prefs.isFingerprintBackedUp(fingerprint)) continue
                    if (db.countByNameAndSize(name, size) > 0) {
                        prefs.markFingerprintBackedUp(fingerprint)
                        continue
                    }

                    UploadWorker.enqueueFromUri(
                        context = applicationContext,
                        uri = doc.uri,
                        displayName = name,
                        isAutoBackup = true,
                        fingerprint = fingerprint,
                        folderName = label
                    )
                    queued++
                }
            }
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

    private fun isCharging(context: Context): Boolean {
        val statusIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    companion object {
        const val PERIODIC_WORK_NAME = "myteledrive_auto_backup"
    }
}
