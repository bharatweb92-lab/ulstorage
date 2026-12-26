package com.teledrive.my.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

enum class FileCategory {
    PHOTO, VIDEO, PDF, ZIP, AUDIO, DOCUMENT, APK, OTHER
}

data class CopiedFileInfo(
    val file: File,
    val displayName: String,
    val size: Long,
    val mimeType: String
)

object FileUtils {

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatDate(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return ""
        val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
        return sdf.format(Date(timestampMillis))
    }

    fun categorize(fileName: String, mimeType: String): FileCategory {
        val cleanName = fileName.removeSuffix(".enc").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        return when {
            mime.startsWith("image/") || cleanName.hasExt("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp") ->
                FileCategory.PHOTO
            mime.startsWith("video/") || cleanName.hasExt("mp4", "mkv", "avi", "mov", "webm", "3gp") ->
                FileCategory.VIDEO
            mime == "application/pdf" || cleanName.hasExt("pdf") ->
                FileCategory.PDF
            mime.contains("zip") || mime.contains("rar") || mime.contains("7z") ||
                mime.contains("tar") || mime.contains("gzip") ||
                cleanName.hasExt("zip", "rar", "7z", "tar", "gz", "bz2", "xz") ->
                FileCategory.ZIP
            mime.startsWith("audio/") || cleanName.hasExt("mp3", "m4a", "wav", "ogg", "flac", "aac", "opus") ->
                FileCategory.AUDIO
            mime == "application/vnd.android.package-archive" || cleanName.hasExt("apk", "xapk", "apks") ->
                FileCategory.APK
            mime.startsWith("text/") || mime.contains("document") || mime.contains("sheet") ||
                mime.contains("presentation") || mime.contains("msword") ||
                cleanName.hasExt("doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "md", "json") ->
                FileCategory.DOCUMENT
            else -> FileCategory.OTHER
        }
    }

    fun isTextLikeFile(fileName: String, mimeType: String): Boolean {
        val clean = fileName.removeSuffix(".enc").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        if (mime.startsWith("text/")) return true
        if (mime in setOf("application/json", "application/xml", "application/javascript")) return true
        return clean.hasExt(
            "txt", "md", "log", "json", "xml", "csv", "yaml", "yml",
            "html", "htm", "css", "js", "ts", "kt", "java", "py", "sh",
            "c", "cpp", "h", "ini", "cfg", "conf", "toml", "gradle", "properties", "sql"
        )
    }

    fun formatDuration(millis: Long): String {
        val totalSec = (millis / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    private fun String.hasExt(vararg exts: String): Boolean =
        exts.any { this.endsWith(".$it") }

    fun getDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return sanitizeFileName(name)
                    }
                }
            }
        }
        val fallback = uri.lastPathSegment?.substringAfterLast('/') ?: "file_${System.currentTimeMillis()}"
        return sanitizeFileName(fallback)
    }

    fun getMimeType(context: Context, uri: Uri, fileName: String): String {
        val fromResolver = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
        if (!fromResolver.isNullOrBlank() && fromResolver != "*/*") return fromResolver
        return guessMimeTypeFromName(fileName)
    }

    fun guessMimeTypeFromName(fileName: String): String {
        val clean = fileName.removeSuffix(".enc")
        val ext = clean.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "apk") return "application/vnd.android.package-archive"
        val guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return guessed ?: "application/octet-stream"
    }

    fun sanitizeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().ifEmpty { "file_${System.currentTimeMillis()}" }

    /**
     * Copies a SAF/Share content URI into app cache/uploads directory preserving filename.
     * TDLib requires a direct local filesystem path for InputFileLocal.
     */
    fun copyUriToCache(context: Context, uri: Uri, overrideName: String? = null): CopiedFileInfo {
        val uploadsDir = File(context.cacheDir, "uploads").apply { mkdirs() }
        val displayName = sanitizeFileName(overrideName ?: getDisplayName(context, uri))
        val mimeType = getMimeType(context, uri, displayName)
        // Unique subfolder avoids filename collisions while keeping the original name for Telegram!
        val itemDir = File(uploadsDir, "${System.currentTimeMillis()}_${(Math.random() * 10000).toInt()}").apply { mkdirs() }
        val destFile = File(itemDir, displayName)

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open file for reading: $displayName")
        input.use { ins ->
            FileOutputStream(destFile).use { outs ->
                ins.copyTo(outs, bufferSize = 64 * 1024)
            }
        }
        return CopiedFileInfo(
            file = destFile,
            displayName = displayName,
            size = destFile.length(),
            mimeType = mimeType
        )
    }

    /**
     * Saves a downloaded local file into public Downloads/MyTeleDrive folder.
     * Returns a user-friendly path/URI string.
     */
    fun saveToDownloads(context: Context, sourceFile: File, fileName: String, mimeType: String): String {
        val safeName = sanitizeFileName(fileName)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { guessMimeTypeFromName(safeName) })
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MyTeleDrive")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create entry in Downloads/MyTeleDrive")
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { inp ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Could not open Downloads output stream")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            "Downloads/MyTeleDrive/$safeName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "MyTeleDrive"
            ).apply { mkdirs() }
            val dest = uniqueFile(dir, safeName)
            FileInputStream(sourceFile).use { inp ->
                FileOutputStream(dest).use { out ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            dest.absolutePath
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($i)$ext")
            i++
        }
        return candidate
    }

    fun getCacheSizeBytes(context: Context): Long {
        fun folderSize(f: File): Long {
            if (!f.exists()) return 0L
            if (f.isFile) return f.length()
            return f.listFiles()?.sumOf { folderSize(it) } ?: 0L
        }
        return folderSize(context.cacheDir)
    }

    fun clearAppCache(context: Context) {
        context.cacheDir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }
}
