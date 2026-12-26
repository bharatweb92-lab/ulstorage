package com.teledrive.my.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.teledrive.my.data.FileCategory
import com.teledrive.my.data.FileStatus
import com.teledrive.my.data.FileUtils
import com.teledrive.my.data.TeleFile
import com.teledrive.my.ui.theme.TgError
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgTextPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import com.teledrive.my.ui.theme.TgWarning
import java.io.File

@Composable
fun FileItem(
    file: TeleFile,
    onClick: () -> Unit,
    onMoreClick: () -> Unit = onClick,
    modifier: Modifier = Modifier
) {
    val category = FileUtils.categorize(file.fileName, file.mimeType)
    val (icon, tint) = categoryVisuals(category)
    val showThumb = category == FileCategory.PHOTO &&
        !file.isEncrypted &&
        !file.localPath.isNullOrBlank() &&
        File(file.localPath).exists()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            if (showThumb) {
                AsyncImage(
                    model = File(file.localPath!!),
                    contentDescription = file.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = file.fileName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = TgTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (file.isEncrypted) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Encrypted",
                        tint = TgWarning,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                val metaText = buildString {
                    append(FileUtils.formatSize(file.fileSize))
                    val date = FileUtils.formatDate(file.uploadDate)
                    if (date.isNotBlank()) {
                        append("  •  ")
                        append(date)
                    }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = TgTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (file.status == FileStatus.FAILED) {
                Text(
                    text = "Upload failed — tap to retry or delete",
                    style = MaterialTheme.typography.labelSmall,
                    color = TgError
                )
            } else if (file.status == FileStatus.UPLOADING) {
                Text(
                    text = "Uploading...",
                    style = MaterialTheme.typography.labelSmall,
                    color = TgPrimary
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        when (file.status) {
            FileStatus.UPLOADING -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp,
                    color = TgPrimary
                )
            }
            FileStatus.FAILED -> {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Failed",
                    tint = TgError,
                    modifier = Modifier.size(22.dp)
                )
            }
            else -> {
                IconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Options",
                        tint = TgTextSecondary
                    )
                }
            }
        }
    }
}

fun categoryVisuals(category: FileCategory): Pair<ImageVector, Color> = when (category) {
    FileCategory.PHOTO -> Icons.Rounded.Image to Color(0xFF4FC3F7)
    FileCategory.VIDEO -> Icons.Rounded.Videocam to Color(0xFFAB47BC)
    FileCategory.PDF -> Icons.Rounded.PictureAsPdf to Color(0xFFEF5350)
    FileCategory.ZIP -> Icons.Rounded.FolderZip to Color(0xFFFFB74D)
    FileCategory.AUDIO -> Icons.Rounded.AudioFile to Color(0xFF66BB6A)
    FileCategory.DOCUMENT -> Icons.Rounded.Description to Color(0xFF5C9CE6)
    FileCategory.APK -> Icons.Rounded.Android to Color(0xFF81C784)
    FileCategory.OTHER -> Icons.Rounded.InsertDriveFile to Color(0xFF90A4AE)
}
