package com.teledrive.my.data

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.util.Locale

data class ScannedBackupItem(
    val file: File,
    val relativeFolder: String,
    val fingerprint: String,
    val size: Long,
    val lastModified: Long,
    val category: FileCategory
)

data class FolderScanSummary(
    val folderName: String,
    val fileCount: Int,
    val totalBytes: Long
)

data class PhoneScanResult(
    val items: List<ScannedBackupItem>,
    val folderSummaries: List<FolderScanSummary>,
    val totalBytes: Long
)

/**
 * Full-Phone Backup scanner for Adrive v2.0.
 * Uses MANAGE_EXTERNAL_STORAGE ("All files access") on Android 11+ to discover
 * every user folder (DCIM, Pictures, Movies, Download, Documents, Music, Recordings,
 * WhatsApp Media, and optional custom folders) while skipping junk/cache files.
 */
object FullBackupScanner {

    private val FOLDER_TAG_REGEX = Regex("\\[folder:([^\\]]+)]")

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    fun formatFolderTag(folderName: String): String {
        val clean = folderName.trim().trim('/').replace("]", "")
        return if (clean.isBlank()) "" else "[folder:$clean]"
    }

    fun parseFolderTag(caption: String?): String {
        if (caption.isNullOrBlank()) return ""
        return FOLDER_TAG_REGEX.find(caption)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    /**
     * Scans the entire user storage according to enabled category toggles,
     * excluded folders, optional max file size, and already-backed-up fingerprints.
     * Results are sorted newest-and-smallest first so important docs & fresh photos upload first.
     */
    suspend fun scanPhone(
        prefs: AppPreferences,
        dao: FileDao,
        includeAlreadyBackedUp: Boolean = false
    ): PhoneScanResult {
        val root = Environment.getExternalStorageDirectory()
        if (!root.exists() || !root.canRead()) {
            return PhoneScanResult(emptyList(), emptyList(), 0L)
        }

        val maxBytes = if (prefs.maxBackupFileSizeMb > 0) {
            prefs.maxBackupFileSizeMb.toLong() * 1024L * 1024L
        } else {
            TelegramClient.MAX_UPLOAD_BYTES
        }
        val excluded = prefs.excludedFolders
        val items = mutableListOf<ScannedBackupItem>()
        val seenPaths = HashSet<String>()

        suspend fun walkDirectory(dir: File, isCustomRoot: Boolean = false) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return
            val stack = ArrayDeque<File>()
            stack.add(dir)

            while (stack.isNotEmpty()) {
                val current = stack.removeLast()
                val children = current.listFiles() ?: continue
                for (child in children) {
                    val name = child.name
                    if (isJunkName(name)) continue

                    if (child.isDirectory) {
                        val relDir = child.relativeTo(root).path.replace('\\', '/')
                        if (isSystemOrJunkPath(relDir)) continue
                        stack.add(child)
                    } else if (child.isFile && child.canRead()) {
                        val size = child.length()
                        if (size <= 0L || size > maxBytes) continue
                        val absPath = child.absolutePath
                        if (!seenPaths.add(absPath)) continue

                        val relFolder = friendlyFolderName(child.parentFile?.relativeTo(root)?.path.orEmpty())
                        if (relFolder in excluded) continue

                        val mime = FileUtils.guessMimeTypeFromName(name)
                        val category = FileUtils.categorize(name, mime)
                        if (!isAllowedByCategory(relFolder, category, prefs, isCustomRoot)) continue

                        val modified = child.lastModified()
                        val fingerprint = "$relFolder/$name|$size|$modified"

                        if (!includeAlreadyBackedUp) {
                            if (prefs.isFingerprintBackedUp(fingerprint)) continue
                            if (dao.countByNameAndSize(name, size) > 0) {
                                prefs.markFingerprintBackedUp(fingerprint)
                                continue
                            }
                        }

                        items.add(
                            ScannedBackupItem(
                                file = child,
                                relativeFolder = relFolder,
                                fingerprint = fingerprint,
                                size = size,
                                lastModified = modified,
                                category = category
                            )
                        )
                    }
                }
            }
        }

        // Standard roots
        val photosRoots = listOf("DCIM", "Pictures")
        val videoRoots = listOf("Movies")
        val downloadRoots = listOf("Download", "Downloads")
        val docsRoots = listOf("Documents", "Music", "Recordings", "Ringtones", "Podcasts", "Audiobooks")
        val whatsappRoots = listOf(
            "Android/media/com.whatsapp/WhatsApp/Media",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media",
            "WhatsApp/Media"
        )

        if (prefs.backupPhotosEnabled || prefs.backupVideosEnabled) {
            for (r in photosRoots) walkDirectory(File(root, r))
        }
        if (prefs.backupVideosEnabled) {
            for (r in videoRoots) walkDirectory(File(root, r))
        }
        if (prefs.backupDownloadsEnabled) {
            for (r in downloadRoots) walkDirectory(File(root, r))
        }
        if (prefs.backupDocsEnabled) {
            for (r in docsRoots) walkDirectory(File(root, r))
        }
        if (prefs.backupWhatsappEnabled) {
            for (r in whatsappRoots) walkDirectory(File(root, r))
        }
        if (prefs.backupCustomFoldersEnabled) {
            val knownTop = (photosRoots + videoRoots + downloadRoots + docsRoots + listOf("Android", "WhatsApp"))
                .map { it.lowercase(Locale.ROOT) }
                .toSet()
            root.listFiles()?.forEach { child ->
                if (child.isDirectory && !isJunkName(child.name)) {
                    if (child.name.lowercase(Locale.ROOT) !in knownTop) {
                        walkDirectory(child, isCustomRoot = true)
                    }
                }
            }
        }

        // Smart sort: group by day (newest first), then smaller files first inside the same day
        // so important docs & today's photos finish quickly instead of blocking on giant videos!
        val sorted = items.sortedWith(
            compareByDescending<ScannedBackupItem> { it.lastModified / (24L * 3600L * 1000L) }
                .thenBy { it.size }
        )

        val summaries = sorted.groupBy { it.relativeFolder }
            .map { (folder, list) ->
                FolderScanSummary(
                    folderName = folder,
                    fileCount = list.size,
                    totalBytes = list.sumOf { it.size }
                )
            }
            .sortedByDescending { it.totalBytes }

        return PhoneScanResult(
            items = sorted,
            folderSummaries = summaries,
            totalBytes = sorted.sumOf { it.size }
        )
    }

    private fun isAllowedByCategory(
        relFolder: String,
        category: FileCategory,
        prefs: AppPreferences,
        isCustomRoot: Boolean
    ): Boolean {
        val lower = relFolder.lowercase(Locale.ROOT)
        if (lower.startsWith("whatsapp")) return prefs.backupWhatsappEnabled
        if (lower.startsWith("download")) return prefs.backupDownloadsEnabled
        if (lower.startsWith("dcim") || lower.startsWith("pictures") || lower.startsWith("movies")) {
            return when (category) {
                FileCategory.VIDEO -> prefs.backupVideosEnabled
                FileCategory.PHOTO -> prefs.backupPhotosEnabled
                else -> prefs.backupDocsEnabled
            }
        }
        if (lower.startsWith("documents") || lower.startsWith("music") ||
            lower.startsWith("recordings") || lower.startsWith("podcasts") ||
            lower.startsWith("audiobooks") || lower.startsWith("ringtones")
        ) {
            return prefs.backupDocsEnabled
        }
        return isCustomRoot && prefs.backupCustomFoldersEnabled
    }

    private fun isJunkName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return name.startsWith(".") ||
            lower.startsWith("trashed-") ||
            lower.endsWith(".tmp") ||
            lower.endsWith(".part") ||
            lower.endsWith(".crdownload") ||
            lower == ".nomedia" ||
            lower == "thumbs.db" ||
            lower == "desktop.ini" ||
            lower == "sent"
    }

    private fun isSystemOrJunkPath(relPath: String): Boolean {
        val lower = relPath.lowercase(Locale.ROOT)
        return lower.startsWith("android/data") ||
            lower.startsWith("android/obb") ||
            lower.contains("/.thumbnails") ||
            lower.contains("/cache") ||
            lower.contains("/.trash") ||
            lower.contains("/private") ||
            lower.contains("whatsapp stickers") ||
            lower.endsWith("/sent")
    }

    private fun friendlyFolderName(rawRel: String): String {
        val norm = rawRel.replace('\\', '/').trim('/')
        if (norm.isBlank()) return "Phone"
        val lower = norm.lowercase(Locale.ROOT)
        return when {
            lower.contains("whatsapp/media/whatsapp ") ->
                "WhatsApp/" + norm.substringAfter("WhatsApp ").trim('/')
            lower.contains("whatsapp business/media/whatsapp business ") ->
                "WhatsApp/" + norm.substringAfter("WhatsApp Business ").trim('/')
            else -> norm
        }
    }
}
