package com.teledrive.my.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Upload/download lifecycle states stored in [TeleFile.status]. */
object TeleStatus {
    const val UPLOADING = "UPLOADING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

/**
 * One file stored in the private Telegram channel.
 *
 * [messageId] is the Telegram message id inside the channel, [fileId] is the
 * persistent TDLib remote file id (survives app restarts, unlike the numeric
 * TDLib file id which is only valid within a session).
 */
@Entity(
    tableName = "tele_files",
    indices = [Index(value = ["messageId"], unique = true)]
)
data class TeleFile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long,
    val fileId: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val uploadDate: Long,
    val localPath: String? = null,
    val status: String = TeleStatus.DONE,
    val isEncrypted: Boolean = false,
    val partNo: Int = 1,
    val totalParts: Int = 1
)
