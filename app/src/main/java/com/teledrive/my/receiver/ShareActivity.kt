package com.teledrive.my.receiver

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.teledrive.my.MainActivity
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.telegram.UploadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Transparent receiver for Android share intents (ACTION_SEND /
 * ACTION_SEND_MULTIPLE). Appears in the share sheet of Gallery, Files,
 * WhatsApp, Camera, etc. as "MyTeleDrive".
 *
 * Shared URIs come with a temporary read grant, so the files are copied to
 * the app cache immediately and then handed to the upload queue.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MyTeleDriveApp
        val uris = extractSharedUris(intent)

        if (uris.isEmpty()) {
            Toast.makeText(this, "No file was shared.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (!app.settings.current.hasApiCredentials) {
            Toast.makeText(
                this,
                "Log in to MyTeleDrive once, then share files here.",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri -> runCatching { copyUriToCache(uri) }.getOrNull() }
                }
                if (files.isEmpty()) {
                    Toast.makeText(this@ShareActivity, "Could not read the shared file(s).", Toast.LENGTH_LONG).show()
                } else {
                    app.uploadManager.enqueueLocalFiles(files)
                    Toast.makeText(
                        this@ShareActivity,
                        if (files.size == 1) "Uploading ${files[0].name} to MyTeleDrive…"
                        else "Uploading ${files.size} files to MyTeleDrive…",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (t: Throwable) {
                Toast.makeText(this@ShareActivity, "Share failed: ${t.message}", Toast.LENGTH_LONG).show()
            } finally {
                finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val result = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { result.add(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { result.addAll(it) }
            }
        }
        // Fallback: some apps only fill the ClipData.
        if (result.isEmpty()) {
            intent.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i).uri?.let { result.add(it) }
                }
            }
        }
        return result.distinct()
    }

    private fun copyUriToCache(uri: Uri): File {
        val name = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "shared_file"
        val safeName = UploadManager.sanitizeFileName(name)
        val dir = File(cacheDir, "shared").apply { mkdirs() }
        val dest = File(dir, safeName)
        var suffix = 1
        var candidate = dest
        while (candidate.exists()) {
            candidate = File(dir, "${dest.nameWithoutExtension}_($suffix).${dest.extension}")
            suffix++
        }
        contentResolver.openInputStream(uri)?.use { input ->
            candidate.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not open $uri")
        return candidate
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
