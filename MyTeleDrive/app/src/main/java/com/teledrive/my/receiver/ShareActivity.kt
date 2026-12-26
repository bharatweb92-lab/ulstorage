package com.teledrive.my.receiver

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.teledrive.my.MainActivity
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.FileUtils
import com.teledrive.my.worker.UploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Invisible receiver activity registered for ACTION_SEND and ACTION_SEND_MULTIPLE.
 * Copies shared files from WhatsApp/Gallery/Files/Camera immediately (while read grants are valid)
 * and queues them for background upload to the user's private Telegram channel.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as MyTeleDriveApp
        if (!app.prefs.isLoggedIn || !app.prefs.hasCredentials()) {
            Toast.makeText(this, "Please login to MyTeleDrive first", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        val uris = extractSharedUris(intent)
        if (uris.isEmpty()) {
            Toast.makeText(this, "No file received to upload", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        Toast.makeText(
            this,
            "Uploading ${uris.size} ${if (uris.size == 1) "file" else "files"} to MyTeleDrive...",
            Toast.LENGTH_SHORT
        ).show()

        lifecycleScope.launch {
            var count = 0
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    runCatching {
                        val copied = FileUtils.copyUriToCache(applicationContext, uri)
                        UploadWorker.enqueueFromLocalFile(
                            context = applicationContext,
                            file = copied.file,
                            displayName = copied.displayName
                        )
                        count++
                    }
                }
            }
            if (count == 0) {
                Toast.makeText(this@ShareActivity, "Could not read shared file", Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }

    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list.orEmpty()
            }
            else -> emptyList()
        }
    }
}
