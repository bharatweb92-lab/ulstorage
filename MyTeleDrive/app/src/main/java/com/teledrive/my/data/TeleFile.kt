package com.teledrive.my.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object FileStatus {
    const val UPLOADING = "UPLOADING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

/**
 * Room entity representing a file stored in the private Telegram channel.
 */
@Entity(
    tableName = "tele_files",
    indices = [
        Index(value = ["messageId"]),
        Index(value = ["fileName"])
    ]
)
data class TeleFile(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val messageId: Long = 0L,
    val fileId: String = "",
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val uploadDate: Long = System.currentTimeMillis(),
    val localPath: String? = null,
    val status: String = FileStatus.UPLOADING,
    val isEncrypted: Boolean = false,
    val partNo: Int = 1,
    val totalParts: Int = 1,
    val folderName: String = ""
)
