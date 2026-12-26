package com.teledrive.my

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.teledrive.my.data.AppPreferences
import com.teledrive.my.data.FileDatabase
import com.teledrive.my.data.TelegramClient
import com.teledrive.my.worker.BackupWorker
import com.teledrive.my.worker.NotificationHelper
import java.io.File
import java.util.concurrent.TimeUnit

class MyTeleDriveApp : Application(), ImageLoaderFactory {

    lateinit var prefs: AppPreferences
        private set

    lateinit var database: FileDatabase
        private set

    lateinit var telegramClient: TelegramClient
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = AppPreferences(this)
        database = FileDatabase.getInstance(this)
        telegramClient = TelegramClient(this, prefs)
        NotificationHelper.createChannels(this)

        if (prefs.hasCredentials()) {
            telegramClient.ensureStarted()
        }
        if ((prefs.autoBackupEnabled && !prefs.backupFolderUri.isNullOrBlank()) || prefs.fullBackupEnabled) {
            schedulePeriodicBackup()
        }
    }

    fun schedulePeriodicBackup() {
        if (!prefs.autoBackupEnabled && !prefs.fullBackupEnabled) return
        val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresCharging(prefs.chargingOnly)
            .build()

        val intervalMin = if (prefs.fullBackupEnabled) {
            prefs.backupIntervalMinutes.coerceAtLeast(15L)
        } else {
            15L
        }

        val request = PeriodicWorkRequestBuilder<BackupWorker>(intervalMin, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            BackupWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelPeriodicBackup() {
        WorkManager.getInstance(this).cancelUniqueWork(BackupWorker.PERIODIC_WORK_NAME)
    }

    fun triggerImmediateBackupCheck() {
        val hasSingleFolder = prefs.autoBackupEnabled && !prefs.backupFolderUri.isNullOrBlank()
        val hasFullBackup = prefs.fullBackupEnabled && !prefs.fullBackupPaused
        if (!hasSingleFolder && !hasFullBackup) return

        val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresCharging(prefs.chargingOnly)
            .build()
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueue(request)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(250L * 1024L * 1024L) // 250 MB fast thumbnail cache
                    .build()
            }
            .crossfade(120)
            .allowHardware(true)
            .respectCacheHeaders(false)
            .build()
    }

    companion object {
        @Volatile
        lateinit var instance: MyTeleDriveApp
            private set
    }
}
