package com.teledrive.my.telegram

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.ContextCompat
import com.teledrive.my.data.FileDao
import com.teledrive.my.data.SettingsStore
import com.teledrive.my.data.TeleFile
import com.teledrive.my.data.TeleStatus
import com.teledrive.my.service.UploadService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class UploadStatus { QUEUED, COPYING, UPLOADING, DONE, FAILED }

/**
 * A single row in the upload queue UI. [progress] is 0f..1f when determinate
 * and -1f when indeterminate (TDLib has not reported bytes yet).
 */
data class UploadJob(
    val id: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val status: UploadStatus = UploadStatus.QUEUED,
    val progress: Float = -1f,
    val uploadedBytes: Long = 0L,
    val error: String? = null,
    val localPath: String? = null,
    val fromBackup: Boolean = false
) {
    val isActive: Boolean
        get() = status == UploadStatus.QUEUED || status == UploadStatus.COPYING || status == UploadStatus.UPLOADING
}

/** Internal work item consumed sequentially by [UploadManager]. */
private data class UploadRequest(
    val jobId: String,
    val fileName: String,
    val declaredSize: Long,
    val mimeType: String,
    val localFile: File? = null,
    val sourceUri: Uri? = null,
    val fromBackup: Boolean = false,
    val deleteAfterUpload: Boolean = false,
    val completable: CompletableDeferred<Boolean>? = null
)

/**
 * Sequential upload queue.
 *
 * Files are uploaded to the Telegram channel one by one. URI sources (share
 * intents, SAF backup folder) are first copied to the cache directory because
 * TDLib needs a real file path. FloodWait errors are retried automatically
 * with a visible countdown; other errors leave a Retry action in the UI.
 */
class UploadManager(
    context: Context,
    private val tdlib: TdlibClient,
    private val dao: FileDao,
    private val settings: SettingsStore
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = kotlinx.coroutines.channels.Channel<UploadRequest>(capacity = kotlinx.coroutines.channels.Channel.UNLIMITED)

    private val _jobs = MutableStateFlow<List<UploadJob>>(emptyList())
    val jobs: StateFlow<List<UploadJob>> = _jobs.asStateFlow()

    /** Jobs currently copying/uploading (shown in the foreground notification). */
    val activeJobs: StateFlow<List<UploadJob>> = _jobs

    init {
        scope.launch {
            for (request in queue) {
                runCatching { process(request) }
                    .onFailure { Log.e(TAG, "Upload processing crashed", it) }
            }
        }
    }

    // ---------------------------------------------------------------- enqueue

    /** Enqueues already-local files (e.g. copies made by the share receiver). */
    fun enqueueLocalFiles(files: List<File>, fromBackup: Boolean = false, startService: Boolean = true) {
        if (files.isEmpty()) return
        val requests = files.map { file ->
            UploadRequest(
                jobId = UUID.randomUUID().toString(),
                fileName = file.name,
                declaredSize = file.length(),
                mimeType = mimeTypeFromName(file.name),
                localFile = file,
                fromBackup = fromBackup,
                deleteAfterUpload = true
            )
        }
        requests.forEach { request ->
            addJob(request)
            queue.trySend(request)
        }
        if (startService) startUploadService(appContext)
    }

    /** Enqueues content URIs (file picker, SAF backup scan). Copied internally. */
    fun enqueueUris(uris: List<Uri>, fromBackup: Boolean = false, startService: Boolean = true) {
        if (uris.isEmpty()) return
        val requests = uris.map { uri ->
            val (name, size) = queryDisplayInfo(uri)
            UploadRequest(
                jobId = UUID.randomUUID().toString(),
                fileName = name,
                declaredSize = size,
                mimeType = appContext.contentResolver.getType(uri) ?: mimeTypeFromName(name),
                sourceUri = uri,
                fromBackup = fromBackup,
                deleteAfterUpload = true
            )
        }
        requests.forEach { request ->
            addJob(request)
            queue.trySend(request)
        }
        if (startService) startUploadService(appContext)
    }

    /**
     * Worker entry point: enqueues URIs and suspends until every job finished
     * (success or failure) or the caller cancels/times out.
     */
    suspend fun enqueueUrisAndAwait(uris: List<Uri>, fromBackup: Boolean = true): Boolean {
        if (uris.isEmpty()) return true
        if (tdlib.loginState.value.phase != LoginPhase.READY) return false
        val completables = uris.map { uri ->
            val (name, size) = queryDisplayInfo(uri)
            val completable = CompletableDeferred<Boolean>()
            val request = UploadRequest(
                jobId = UUID.randomUUID().toString(),
                fileName = name,
                declaredSize = size,
                mimeType = appContext.contentResolver.getType(uri) ?: mimeTypeFromName(name),
                sourceUri = uri,
                fromBackup = fromBackup,
                deleteAfterUpload = true,
                completable = completable
            )
            addJob(request)
            queue.trySend(request)
            completable
        }
        return completables.all { runCatching { it.await() }.getOrDefault(false) }
    }

    // ------------------------------------------------------------------- jobs

    private fun addJob(request: UploadRequest) {
        val job = UploadJob(
            id = request.jobId,
            fileName = request.fileName,
            fileSize = request.declaredSize,
            mimeType = request.mimeType,
            localPath = request.localFile?.absolutePath,
            fromBackup = request.fromBackup
        )
        _jobs.update { it + job }
    }

    private fun updateJob(jobId: String, transform: (UploadJob) -> UploadJob) {
        _jobs.update { list -> list.map { if (it.id == jobId) transform(it) else it } }
    }

    /** Re-queues a failed job (its local cache copy is kept for this). */
    fun retryJob(jobId: String) {
        val job = _jobs.value.firstOrNull { it.id == jobId } ?: return
        if (job.isActive) return
        val path = job.localPath
        val file = path?.let(::File)?.takeIf { it.exists() }
        updateJob(jobId) { it.copy(status = UploadStatus.QUEUED, progress = -1f, error = null) }
        queue.trySend(
            UploadRequest(
                jobId = jobId,
                fileName = job.fileName,
                declaredSize = job.fileSize,
                mimeType = job.mimeType,
                localFile = file,
                sourceUri = if (file == null) null else null,
                fromBackup = job.fromBackup,
                deleteAfterUpload = file != null
            )
        )
        startUploadService(appContext)
    }

    fun dismissJob(jobId: String) {
        val job = _jobs.value.firstOrNull { it.id == jobId } ?: return
        if (job.isActive) return
        job.localPath?.let { runCatching { File(it).delete() } }
        _jobs.update { list -> list.filterNot { it.id == jobId } }
    }

    fun clearFinishedJobs() {
        _jobs.update { list -> list.filter { it.isActive } }
    }

    // -------------------------------------------------------------- processing

    private suspend fun process(request: UploadRequest) {
        val jobId = request.jobId
        val wakeLock = acquireWakeLock()
        try {
            // 1) Materialise a real file (copy URI sources into the cache).
            val sourceFile: File = when {
                request.localFile != null -> request.localFile
                request.sourceUri != null -> {
                    updateJob(jobId) { it.copy(status = UploadStatus.COPYING, progress = 0f) }
                    val dest = tempCacheFile(request.fileName)
                    copyUriToFile(request.sourceUri, dest, request.declaredSize) { copied, total ->
                        updateJob(jobId) {
                            it.copy(
                                progress = if (total > 0) copied.toFloat() / total.toFloat() else -1f,
                                uploadedBytes = copied
                            )
                        }
                    }
                    updateJob(jobId) { it.copy(localPath = dest.absolutePath) }
                    dest
                }
                else -> throw IllegalStateException("Upload request has no file source.")
            }

            // 2) Upload with automatic FloodWait retries.
            var floodRetries = 0
            while (true) {
                updateJob(jobId) {
                    it.copy(status = UploadStatus.UPLOADING, progress = -1f, uploadedBytes = 0L, error = null, localPath = sourceFile.absolutePath)
                }
                try {
                    val message = tdlib.uploadDocument(sourceFile.absolutePath, request.fileName) { uploaded, total ->
                        updateJob(jobId) {
                            it.copy(
                                progress = if (total > 0) uploaded.toFloat() / total.toFloat() else -1f,
                                uploadedBytes = uploaded
                            )
                        }
                    }
                    val remoteId = tdlib.fileOf(message.content)?.remote?.id ?: ""
                    dao.insert(
                        TeleFile(
                            messageId = message.id,
                            fileId = remoteId,
                            fileName = request.fileName,
                            fileSize = sourceFile.length(),
                            mimeType = request.mimeType,
                            uploadDate = System.currentTimeMillis(),
                            localPath = null,
                            status = TeleStatus.DONE
                        )
                    )
                    updateJob(jobId) {
                        it.copy(status = UploadStatus.DONE, progress = 1f, uploadedBytes = sourceFile.length(), error = null)
                    }
                    request.completable?.complete(true)
                    return
                } catch (t: Throwable) {
                    val tdError = t as? TdException
                    if (tdError != null && tdError.isFloodWait && floodRetries < MAX_FLOOD_RETRIES) {
                        floodRetries++
                        var waitSeconds = (tdError.floodWaitSeconds ?: 30).coerceIn(5, 600)
                        while (waitSeconds > 0) {
                            updateJob(jobId) {
                                it.copy(
                                    status = UploadStatus.UPLOADING,
                                    progress = -1f,
                                    error = "Telegram rate limit (FloodWait) — retrying automatically in ${waitSeconds}s (attempt $floodRetries/$MAX_FLOOD_RETRIES)"
                                )
                            }
                            delay(1_000L)
                            waitSeconds--
                        }
                        continue
                    }
                    Log.e(TAG, "Upload failed for ${request.fileName}", t)
                    updateJob(jobId) {
                        it.copy(status = UploadStatus.FAILED, progress = -1f, error = tdlib.humanError(t))
                    }
                    request.completable?.complete(false)
                    return
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Upload failed for ${request.fileName}", t)
            updateJob(jobId) {
                it.copy(status = UploadStatus.FAILED, progress = -1f, error = tdlib.humanError(t))
            }
            request.completable?.complete(false)
        } finally {
            releaseWakeLock(wakeLock)
            if (request.deleteAfterUpload) {
                val job = _jobs.value.firstOrNull { it.id == jobId }
                // Keep the cache copy of FAILED jobs so Retry works; delete it on success/dismiss.
                if (job?.status == UploadStatus.DONE) {
                    job.localPath?.let { runCatching { File(it).delete() } }
                }
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun acquireWakeLock(): PowerManager.WakeLock? {
        return try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyTeleDrive:Upload").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not acquire wake lock", t)
            null
        }
    }

    private fun releaseWakeLock(wakeLock: PowerManager.WakeLock?) {
        try {
            if (wakeLock?.isHeld == true) wakeLock.release()
        } catch (_: Throwable) {
        }
    }

    private fun tempCacheFile(displayName: String): File {
        val dir = File(appContext.cacheDir, "uploads").apply { mkdirs() }
        return File(dir, "${UUID.randomUUID().short()}_${sanitizeFileName(displayName)}")
    }

    private fun copyUriToFile(uri: Uri, dest: File, declaredSize: Long, onProgress: (Long, Long) -> Unit) {
        val total = if (declaredSize > 0) declaredSize else 0L
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output ->
                val buffer = ByteArray(256 * 1024)
                var copied = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    onProgress(copied, if (total > 0) total else copied)
                }
            }
        } ?: throw IllegalStateException("Could not open shared/picked file.")
    }

    private fun queryDisplayInfo(uri: Uri): Pair<String, Long> {
        var name = "file_${System.currentTimeMillis()}"
        var size = 0L
        try {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        } catch (_: Throwable) {
        }
        // Fall back to the last path segment for providers without DISPLAY_NAME.
        if (name.startsWith("file_")) {
            uri.lastPathSegment?.substringAfterLast('/')?.let { if (it.isNotBlank()) name = it }
        }
        return sanitizeFileName(name) to size
    }

    companion object {
        private const val TAG = "UploadManager"
        private const val MAX_FLOOD_RETRIES = 5
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60L * 60L * 1000L // 6 hours safety cap

        fun mimeTypeFromName(name: String): String {
            return when (name.substringAfterLast('.', "").lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "mov" -> "video/quicktime"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "wav" -> "audio/wav"
                "pdf" -> "application/pdf"
                "zip" -> "application/zip"
                "apk" -> "application/vnd.android.package-archive"
                "txt" -> "text/plain"
                "doc" -> "application/msword"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xls" -> "application/vnd.ms-excel"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                else -> "application/octet-stream"
            }
        }

        fun sanitizeFileName(name: String): String {
            val cleaned = name.replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001F]"), "_").trim()
            return cleaned.ifBlank { "file_${System.currentTimeMillis()}" }
        }
    }
}

private fun UUID.short(): String = toString().take(8)

/** Starts the upload foreground service, swallowing background-start limits. */
fun startUploadService(context: Context) {
    try {
        ContextCompat.startForegroundService(context, android.content.Intent(context, UploadService::class.java))
    } catch (t: Throwable) {
        // Android 12+ forbids starting foreground services from the background
        // (e.g. inside the backup worker). Uploads still run in-process; the
        // service/notification appears next time the user opens the app.
        Log.w("UploadManager", "Could not start upload service", t)
    }
}
