package com.teledrive.my.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FileDao {

    @Query("SELECT * FROM tele_files ORDER BY uploadDate DESC, id DESC")
    fun observeAll(): Flow<List<TeleFile>>

    @Query(
        "SELECT * FROM tele_files " +
            "WHERE fileName LIKE '%' || :query || '%' " +
            "ORDER BY uploadDate DESC, id DESC"
    )
    fun search(query: String): Flow<List<TeleFile>>

    @Query("SELECT DISTINCT folderName FROM tele_files WHERE folderName != '' ORDER BY folderName ASC")
    fun observeFolders(): Flow<List<String>>

    @Query("SELECT * FROM tele_files WHERE status = :status ORDER BY uploadDate DESC")
    fun observeByStatus(status: String): Flow<List<TeleFile>>

    /** One-shot snapshot of every cloud-backup file (used by Download All worker). */
    @Query("SELECT * FROM tele_files WHERE status = 'DONE' ORDER BY uploadDate DESC, id DESC")
    suspend fun getAllDone(): List<TeleFile>

    @Query("SELECT * FROM tele_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TeleFile?

    @Query("SELECT * FROM tele_files WHERE messageId = :messageId LIMIT 1")
    suspend fun getByMessageId(messageId: Long): TeleFile?

    @Query(
        "SELECT COUNT(*) FROM tele_files " +
            "WHERE fileName = :fileName AND fileSize = :fileSize AND status = 'DONE'"
    )
    suspend fun countByNameAndSize(fileName: String, fileSize: Long): Int

    @Query(
        "SELECT COUNT(*) FROM tele_files " +
            "WHERE fileName = :fileName AND fileSize = :fileSize AND uploadDate = :uploadDate AND status = 'DONE'"
    )
    suspend fun countExactDuplicate(fileName: String, fileSize: Long, uploadDate: Long): Int

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM tele_files WHERE status = 'DONE'")
    fun observeTotalSize(): Flow<Long>

    @Query("SELECT COUNT(*) FROM tele_files WHERE status = 'DONE'")
    fun observeDoneCount(): Flow<Int>

    @Query("SELECT messageId FROM tele_files WHERE messageId > 0")
    suspend fun getAllMessageIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(file: TeleFile): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(files: List<TeleFile>)

    @Update
    suspend fun update(file: TeleFile)

    @Query(
        "UPDATE tele_files SET messageId = :messageId, fileId = :fileId, status = :status, uploadDate = :uploadDate, folderName = :folderName " +
            "WHERE id = :id"
    )
    suspend fun markDone(
        id: Long,
        messageId: Long,
        fileId: String,
        status: String = FileStatus.DONE,
        uploadDate: Long = System.currentTimeMillis(),
        folderName: String = ""
    )

    @Query("UPDATE tele_files SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("UPDATE tele_files SET localPath = :localPath WHERE id = :id")
    suspend fun updateLocalPath(id: Long, localPath: String?)

    @Query("DELETE FROM tele_files WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM tele_files WHERE messageId = :messageId")
    suspend fun deleteByMessageId(messageId: Long)

    @Query("DELETE FROM tele_files WHERE status = 'DONE' AND messageId > 0 AND messageId NOT IN (:activeIds)")
    suspend fun deleteDoneNotIn(activeIds: List<Long>)

    @Query("DELETE FROM tele_files WHERE status = 'DONE' AND messageId > 0")
    suspend fun deleteAllDone()

    @Query("DELETE FROM tele_files")
    suspend fun deleteAll()
}
