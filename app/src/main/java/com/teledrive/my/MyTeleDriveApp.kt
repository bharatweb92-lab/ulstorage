package com.teledrive.my

import android.app.Application
import com.teledrive.my.data.FileDatabase
import com.teledrive.my.data.SettingsStore
import com.teledrive.my.service.Notifications
import com.teledrive.my.telegram.TdlibClient
import com.teledrive.my.telegram.UploadManager
import com.teledrive.my.worker.BackupScheduler

/**
 * Application entry point. Owns the app-wide singletons (settings, database,
 * Telegram client, upload queue) and restores the Telegram session on launch.
 */
class MyTeleDriveApp : Application() {

    lateinit var settings: SettingsStore
        private set

    lateinit var database: FileDatabase
        private set

    lateinit var telegram: TdlibClient
        private set

    lateinit var uploadManager: UploadManager
        private set

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)

        settings = SettingsStore(this)
        database = FileDatabase.get(this)
        telegram = TdlibClient(this, settings, database.fileDao())
        uploadManager = UploadManager(this, telegram, database.fileDao(), settings)

        // Restore the persistent TDLib session if the user already logged in
        // (no-op when no api credentials have been entered yet).
        telegram.start()

        if (settings.current.autoBackupEnabled && settings.current.backupFolderUri.isNotBlank()) {
            BackupScheduler.schedule(this)
        }
    }
}
