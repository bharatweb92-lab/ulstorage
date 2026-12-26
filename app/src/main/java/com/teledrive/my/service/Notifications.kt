package com.teledrive.my.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

/** Notification channels and small helpers shared by uploads/downloads. */
object Notifications {
    const val CHANNEL_UPLOADS = "uploads"
    const val CHANNEL_DOWNLOADS = "downloads"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_UPLOADS, "Uploads", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progress of files uploading to your Telegram channel"
                    setShowBadge(false)
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_DOWNLOADS, "Downloads", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Files downloaded back to this phone"
                    setShowBadge(false)
                }
            )
        }
    }

    fun uploadNotification(
        context: Context,
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_UPLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (indeterminate) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), false)
        }
        return builder.build()
    }

    fun downloadDoneNotification(context: Context, fileName: String): Notification {
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download finished")
            .setContentText(fileName)
            .setAutoCancel(true)
            .build()
    }

    fun simpleDownloadNotification(context: Context, text: String): Notification {
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("MyTeleDrive download")
            .setContentText(text)
            .setAutoCancel(true)
            .build()
    }
}
