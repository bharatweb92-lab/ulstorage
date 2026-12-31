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

/**
 * One-tap "Download All" buckets (Adrive v2.1.0).
 * Each bucket maps to a separate phone folder so photos show up in Gallery,
 * videos in Gallery/Movies, audio in Music, and documents in Documents.
 */
enum class BulkDownloadCategory(
    val label: String,
    val defaultRelativePath: String
) {
    ALL("All files", "Adrive"),
    PHOTOS("Photos", "Pictures/Adrive"),
    VIDEOS("Videos", "Movies/Adrive"),
    AUDIO("Audio", "Music/Adrive"),
    DOCUMENTS("Documents & PDFs", "Documents/Adrive"),
    OTHERS("ZIP, APK & Others", "Download/Adrive");

    fun matches(category: FileCategory): Boolean = when (this) {
        ALL -> true
        PHOTOS -> category == FileCategory.PHOTO
        VIDEOS -> category == FileCategory.VIDEO
        AUDIO -> category == FileCategory.AUDIO
        DOCUMENTS -> category == FileCategory.PDF || category == FileCategory.DOCUMENT
        OTHERS -> category == FileCategory.ZIP || category == FileCategory.APK ||
            category == FileCategory.OTHER
    }

    companion object {
        fun fromName(name: String?): BulkDownloadCategory =
            entries.firstOrNull { it.name == name } ?: ALL

        fun forFileCategory(category: FileCategory): BulkDownloadCategory = when (category) {
            FileCategory.PHOTO -> PHOTOS
            FileCategory.VIDEO -> VIDEOS
            FileCategory.AUDIO -> AUDIO
            FileCategory.PDF, FileCategory.DOCUMENT -> DOCUMENTS
            else -> OTHERS
        }
    }
}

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

    /**
     * Destination folder (MediaStore RELATIVE_PATH) for a bulk download.
     * Photos -> Pictures/Adrive, Videos -> Movies/Adrive, Audio -> Music/Adrive,
     * Docs/PDFs -> Documents/Adrive, everything else -> Download/Adrive.
     * The original backup folder (from the [folder:...] Telegram caption tag) is
     * preserved as a sub-folder so a whole-phone restore keeps its structure,
     * e.g. a DCIM/Camera photo lands in Pictures/Adrive/DCIM/Camera.
     */
    fun bulkRelativePath(fileName: String, mimeType: String, folderName: String): String {
        val category = categorize(fileName, mimeType)
        val base = BulkDownloadCategory.forFileCategory(category).defaultRelativePath
        if (folderName.isBlank()) return base

        // Strip a leading root that matches the base collection ("Pictures/..." etc.)
        val rootToStrip = base.substringBefore('/')
        var segments = folderName.replace('\\', '/').split('/')
            .map { sanitizeFolderSegment(it) }
            .filter { it.isNotBlank() }
        if (segments.isNotEmpty() && segments.first().equals(rootToStrip, ignoreCase = true)) {
            segments = segments.drop(1)
        }
        if (segments.isEmpty()) return base
        return (listOf(base) + segments.take(3)).joinToString("/")
    }

    private fun sanitizeFolderSegment(raw: String): String {
        val clean = sanitizeFileName(raw.trim())
        return if (clean == "." || clean == "..") "" else clean.take(60)
    }

    /** MediaStore collection that owns files under [relativePath]. */
    private fun collectionForRelativePath(relativePath: String): Uri {
        val first = relativePath.substringBefore('/').lowercase(Locale.ROOT)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (first) {
                "pictures" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                "movies" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                "music" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                "download", "downloads" -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                // Documents (and any generic folder) go through the Files collection
                else -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Files.getContentUri("external")
        }
    }

    private fun normalizeRelativePath(path: String?): String =
        path?.trim()?.trim('/').orEmpty()

    /**
     * True when a file with this name already exists on the phone in [relativePath]
     * (and, when [expectedSize] > 0, with the same size). Used by Download All so
     * re-tapping "Download All Photos" instantly skips files already saved.
     */
    fun existsInPhoneStorage(
        context: Context,
        relativePath: String,
        displayName: String,
        expectedSize: Long = 0L
    ): Boolean {
        val safeName = sanitizeFileName(displayName)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStorageDirectory(), relativePath)
            val candidate = File(dir, safeName)
            return candidate.exists() &&
                (expectedSize <= 0L || candidate.length() == expectedSize)
        }
        return runCatching {
            val collection = collectionForRelativePath(relativePath)
            val projection = arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.RELATIVE_PATH
            )
            context.contentResolver.query(
                collection, projection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(safeName), null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val relIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    if (!normalizeRelativePath(cursor.getString(relIdx))
                            .equals(relativePath.trim('/'), ignoreCase = true)
                    ) continue
                    if (expectedSize <= 0L || cursor.getLong(sizeIdx) == expectedSize) return true
                }
                false
            } ?: false
        }.getOrDefault(false)
    }

    private fun existingNamesInFolder(
        context: Context,
        collection: Uri,
        relativePath: String
    ): Set<String> {
        val names = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(relativePath.trim('/') + "/"), null
            )?.use { cursor ->
                val idx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    cursor.getString(idx)?.let { names.add(it) }
                }
            }
        }
        return names
    }

    private fun uniqueDisplayName(desired: String, existing: Set<String>): String {
        if (desired !in existing) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$base ($i)$ext"
            if (candidate !in existing) return candidate
            i++
        }
    }

    /**
     * Saves [sourceFile] into phone storage under [relativePath]
     * (e.g. "Pictures/Adrive/DCIM/Camera"). Returns the user-friendly location
     * such as "Pictures/Adrive/DCIM/Camera/IMG_1.jpg".
     */
    fun saveToFolder(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String,
        relativePath: String
    ): String {
        val safeName = sanitizeFileName(fileName)
        val mime = mimeType.ifBlank { guessMimeTypeFromName(safeName) }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = collectionForRelativePath(relativePath)
            val finalName = uniqueDisplayName(
                safeName,
                existingNamesInFolder(context, collection, relativePath)
            )
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath.trim('/'))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val itemUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Could not create file in $relativePath")
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { inp ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Could not open output stream for $finalName")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            "${relativePath.trim('/')}/$finalName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStorageDirectory(), relativePath)
                .apply { mkdirs() }
            val dest = uniqueFile(dir, safeName)
            FileInputStream(sourceFile).use { inp ->
                FileOutputStream(dest).use { out ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            "${relativePath.trim('/')}/${dest.name}"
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
