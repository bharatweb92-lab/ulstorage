package com.teledrive.my.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pending
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.teledrive.my.data.TeleFile
import com.teledrive.my.telegram.UploadJob
import com.teledrive.my.telegram.UploadStatus
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// --------------------------------------------------------------- formatting

fun formatFileSize(bytes: Long): String {
    if (bytes < 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return if (unit < 0) "$bytes B"
    else String.format(Locale.US, "%.1f %s", value, units[unit])
}

fun formatDate(millis: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(millis))

// ---------------------------------------------------------------- file kind

enum class FileKind(val label: String) {
    IMAGE("Image"), VIDEO("Video"), AUDIO("Audio"), PDF("PDF"), ZIP("Archive"),
    APK("APK"), DOC("Document"), OTHER("File")
}

fun kindOf(file: TeleFile): FileKind {
    val mime = file.mimeType.lowercase()
    val ext = file.fileName.substringAfterLast('.', "").lowercase()
    return when {
        mime.startsWith("image/") || ext in listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic") -> FileKind.IMAGE
        mime.startsWith("video/") || ext in listOf("mp4", "mkv", "avi", "mov", "webm", "3gp") -> FileKind.VIDEO
        mime.startsWith("audio/") || ext in listOf("mp3", "wav", "m4a", "ogg", "flac", "aac") -> FileKind.AUDIO
        mime == "application/pdf" || ext == "pdf" -> FileKind.PDF
        ext == "apk" || mime == "application/vnd.android.package-archive" -> FileKind.APK
        ext in listOf("zip", "rar", "7z", "tar", "gz") || mime.contains("zip") -> FileKind.ZIP
        mime.startsWith("text/") || ext in listOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "csv", "json") -> FileKind.DOC
        else -> FileKind.OTHER
    }
}

private fun kindIcon(kind: FileKind): ImageVector = when (kind) {
    FileKind.IMAGE -> Icons.Filled.Image
    FileKind.VIDEO -> Icons.Filled.Movie
    FileKind.AUDIO -> Icons.Filled.Audiotrack
    FileKind.PDF -> Icons.Filled.PictureAsPdf
    FileKind.ZIP -> Icons.Filled.Archive
    FileKind.APK -> Icons.Filled.Android
    FileKind.DOC -> Icons.Filled.Description
    FileKind.OTHER -> Icons.Filled.InsertDriveFile
}

private fun kindColor(kind: FileKind): Color = when (kind) {
    FileKind.IMAGE -> Color(0xFF7BC47F)
    FileKind.VIDEO -> Color(0xFFBA68C8)
    FileKind.AUDIO -> Color(0xFFFFB74D)
    FileKind.PDF -> Color(0xFFE57373)
    FileKind.ZIP -> Color(0xFFF4C95D)
    FileKind.APK -> Color(0xFF81C784)
    FileKind.DOC -> Color(0xFF64B5F6)
    FileKind.OTHER -> Color(0xFF90A4AE)
}

@Composable
fun FileKindBadge(kind: FileKind, modifier: Modifier = Modifier, iconSize: Int = 24) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(kindColor(kind).copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = kindIcon(kind),
            contentDescription = kind.label,
            tint = kindColor(kind),
            modifier = Modifier.size(iconSize.dp)
        )
    }
}

// ---------------------------------------------------------------- tele file

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeleFileRow(
    file: TeleFile,
    downloadProgress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val kind = kindOf(file)
    val localImagePath = file.localPath?.takeIf { path ->
        kind == FileKind.IMAGE && !path.startsWith("content://") && File(path).exists()
    }

    androidx.compose.material3.Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (localImagePath != null) {
                    AsyncImage(
                        model = localImagePath,
                        contentDescription = file.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                } else {
                    FileKindBadge(kind)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatFileSize(file.fileSize)}  •  ${formatDate(file.uploadDate)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (downloadProgress != null) {
                    if (downloadProgress >= 0f) {
                        Text(
                            text = "${(downloadProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
            if (downloadProgress != null && downloadProgress >= 0f) {
                Spacer(Modifier.size(8.dp))
                LinearProgressIndicator(
                    progress = { downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

// ---------------------------------------------------------------- upload job

@Composable
fun UploadJobRow(
    job: UploadJob,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (job.status == UploadStatus.FAILED) {
                Icon(Icons.Filled.Pending, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            } else {
                FileKindBadge(
                    kindOf(TeleFile(messageId = 0, fileId = "", fileName = job.fileName, fileSize = job.fileSize, mimeType = job.mimeType, uploadDate = 0)),
                    iconSize = 20
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = job.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusText = when (job.status) {
                    UploadStatus.QUEUED -> "Queued • ${formatFileSize(job.fileSize)}"
                    UploadStatus.COPYING -> "Preparing file… ${formatFileSize(job.uploadedBytes)} / ${formatFileSize(job.fileSize)}"
                    UploadStatus.UPLOADING -> {
                        if (job.progress >= 0f) {
                            "Uploading… ${(job.progress * 100).toInt()}% (${formatFileSize(job.uploadedBytes)} / ${formatFileSize(job.fileSize)})"
                        } else {
                            "Uploading to Telegram… ${formatFileSize(job.fileSize)}"
                        }
                    }
                    UploadStatus.DONE -> "Uploaded ✓ ${formatFileSize(job.fileSize)}"
                    UploadStatus.FAILED -> "Failed"
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (job.status == UploadStatus.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        when (job.status) {
            UploadStatus.DONE -> {
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    color = Color(0xFF66BB6A)
                )
            }
            UploadStatus.FAILED -> {
                job.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Row(modifier = Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = onRetry) { Text("Retry") }
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
            else -> {
                if (job.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { job.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                job.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}
