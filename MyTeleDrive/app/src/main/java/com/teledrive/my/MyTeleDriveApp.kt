package com.teledrive.my

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.teledrive.my.data.AppPreferences
import com.teledrive.my.data.FileDatabase
import com.teledrive.my.data.TelegramClient
import com.teledrive.my.worker.BackupWorker
import com.teledrive.my.worker.NotificationHelper
import java.util.concurrent.TimeUnit

class MyTeleDriveApp : Application() {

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
        if (prefs.autoBackupEnabled && !prefs.backupFolderUri.isNullOrBlank()) {
            schedulePeriodicBackup()
        }
    }

    fun schedulePeriodicBackup() {
        val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val request = PeriodicWorkRequestBuilder<BackupWorker>(15, TimeUnit.MINUTES)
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
        if (!prefs.autoBackupEnabled || prefs.backupFolderUri.isNullOrBlank()) return
        val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueue(request)
    }

    companion object {
        @Volatile
        lateinit var instance: MyTeleDriveApp
            private set
    }
}
