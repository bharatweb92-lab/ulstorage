package com.teledrive.my.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.telegram.UploadStatus
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that mirrors the upload queue into a persistent
 * notification so large uploads keep running (and stay resumable in spirit)
 * while the user uses other apps.
 */
class UploadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)

        val app = application as MyTeleDriveApp
        // Show a notification immediately; startForeground must be called quickly.
        startInForeground("Uploading to MyTeleDrive…", "", 0, true)

        scope.launch {
            app.uploadManager.jobs
                .distinctUntilChangedBy { jobs ->
                    jobs.filter { it.isActive }.map { it.id to (it.progress * 100).toInt() } to
                        jobs.filter { it.isActive }.map { it.error }
                }
                .collect { jobs ->
                    val active = jobs.firstOrNull { it.status == UploadStatus.UPLOADING || it.status == UploadStatus.COPYING }
                        ?: jobs.firstOrNull { it.isActive }
                    if (active == null) {
                        // Queue drained: leave foreground and stop ourselves.
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        val doneCount = jobs.count { it.status == UploadStatus.DONE }
                        val text = buildString {
                            append(active.fileName)
                            if (jobs.size > 1) append("  •  ${doneCount + 1}/${jobs.size}")
                            active.error?.let { append("\n"); append(it) }
                        }
                        val percent = if (active.progress >= 0f) (active.progress * 100).toInt() else 0
                        val notification = Notifications.uploadNotification(
                            context = this@UploadService,
                            title = "Uploading to MyTeleDrive",
                            text = text,
                            progressPercent = percent,
                            indeterminate = active.progress < 0f
                        )
                        val manager = getSystemService(android.app.NotificationManager::class.java)
                        manager?.notify(NOTIFICATION_ID, notification)
                    }
                }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return Service.START_STICKY
    }

    private fun startInForeground(title: String, text: String, percent: Int, indeterminate: Boolean) {
        val notification = Notifications.uploadNotification(this, title, text, percent, indeterminate)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            // Some OEM builds reject the optimistic foreground start; retry plainly.
            Log.w(TAG, "Typed startForeground failed, retrying", t)
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    companion object {
        private const val TAG = "UploadService"
        const val NOTIFICATION_ID = 1001
    }
}
