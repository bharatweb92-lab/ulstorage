package com.teledrive.my.worker

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.teledrive.my.MainActivity

object NotificationHelper {

    const val CHANNEL_UPLOADS = "myteledrive_uploads"
    const val CHANNEL_DOWNLOADS = "myteledrive_downloads"
    const val CHANNEL_BACKUP = "myteledrive_backup"

    const val NOTIF_UPLOAD_PROGRESS = 1001
    const val NOTIF_UPLOAD_DONE = 1002
    const val NOTIF_DOWNLOAD_PROGRESS = 2001
    const val NOTIF_DOWNLOAD_DONE = 2002
    const val NOTIF_BULK_DOWNLOAD_PROGRESS = 2003
    const val NOTIF_BULK_DOWNLOAD_DONE = 2004

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val uploads = NotificationChannel(
            CHANNEL_UPLOADS,
            "Uploads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "File upload progress and status"
        }

        val downloads = NotificationChannel(
            CHANNEL_DOWNLOADS,
            "Downloads",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "File download progress and completion alerts"
        }

        val backup = NotificationChannel(
            CHANNEL_BACKUP,
            "Auto-Backup",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Background folder backup alerts"
        }

        manager.createNotificationChannels(listOf(uploads, downloads, backup))
    }

    private fun canNotify(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildUploadProgressNotification(
        context: Context,
        fileName: String,
        progress: Int,
        subText: String? = null
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_UPLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Uploading $fileName")
            .setContentText(subText ?: "$progress%")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(context))
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    fun notifyUploadComplete(context: Context, fileName: String) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, CHANNEL_UPLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("Uploaded to Adrive")
            .setContentText(fileName)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        manager.notify((NOTIF_UPLOAD_DONE + fileName.hashCode()) and 0x7FFFFFFF, n)
    }

    fun notifyUploadFailed(context: Context, fileName: String, reason: String) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, CHANNEL_UPLOADS)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Upload failed: $fileName")
            .setContentText(reason)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        manager.notify((NOTIF_UPLOAD_DONE + fileName.hashCode()) and 0x7FFFFFFF, n)
    }

    fun notifyDownloadProgress(context: Context, fileName: String, progress: Int) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $fileName")
            .setContentText("$progress%")
            .setProgress(100, progress.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(context))
            .build()
        manager.notify(NOTIF_DOWNLOAD_PROGRESS, n)
    }

    fun buildBulkDownloadProgressNotification(
        context: Context,
        title: String,
        subText: String,
        progress: Int
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(subText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(context))
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    fun notifyBulkDownloadComplete(
        context: Context,
        categoryLabel: String,
        downloaded: Int,
        skipped: Int,
        failed: Int,
        savedIn: String
    ) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIF_BULK_DOWNLOAD_PROGRESS)
        val summary = buildString {
            append("$downloaded downloaded")
            if (skipped > 0) append(" • $skipped already on phone")
            if (failed > 0) append(" • $failed failed")
        }
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download All — $categoryLabel complete")
            .setContentText("$summary\nSaved in $savedIn")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary. Saved in $savedIn"))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        manager.notify(NOTIF_BULK_DOWNLOAD_DONE, n)
    }

    fun cancelBulkDownloadProgress(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIF_BULK_DOWNLOAD_PROGRESS)
    }

    fun notifyDownloadComplete(context: Context, fileName: String, savedLocation: String) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIF_DOWNLOAD_PROGRESS)
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Downloaded $fileName")
            .setContentText("Saved to $savedLocation")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        manager.notify((NOTIF_DOWNLOAD_DONE + fileName.hashCode()) and 0x7FFFFFFF, n)
    }
}
