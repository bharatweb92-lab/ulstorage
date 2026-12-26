package com.teledrive.my.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FileDao {

    @Query("SELECT * FROM tele_files ORDER BY uploadDate DESC")
    fun observeAll(): Flow<List<TeleFile>>

    @Query("SELECT * FROM tele_files ORDER BY uploadDate DESC")
    suspend fun getAll(): List<TeleFile>

    @Query("SELECT * FROM tele_files WHERE messageId = :messageId LIMIT 1")
    suspend fun getByMessageId(messageId: Long): TeleFile?

    @Query("SELECT * FROM tele_files WHERE fileName = :fileName AND fileSize = :fileSize LIMIT 1")
    suspend fun getByNameAndSize(fileName: String, fileSize: Long): TeleFile?

    /** Used by auto-backup to avoid uploading the same file twice. */
    @Query("SELECT COUNT(*) > 0 FROM tele_files WHERE fileName = :fileName AND fileSize = :fileSize AND status = 'DONE'")
    suspend fun existsDoneByNameAndSize(fileName: String, fileSize: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(file: TeleFile): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(files: List<TeleFile>)

    @Update
    suspend fun update(file: TeleFile)

    @Query("UPDATE tele_files SET localPath = :localPath WHERE id = :id")
    suspend fun setLocalPath(id: Long, localPath: String?)

    @Query("UPDATE tele_files SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    @Query("DELETE FROM tele_files WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM tele_files WHERE messageId = :messageId")
    suspend fun deleteByMessageId(messageId: Long)

    @Query("DELETE FROM tele_files")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM tele_files")
    suspend fun count(): Int

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM tele_files")
    suspend fun totalSize(): Long
}

@Database(entities = [TeleFile::class], version = 1, exportSchema = false)
abstract class FileDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao

    companion object {
        @Volatile
        private var instance: FileDatabase? = null

        fun get(context: Context): FileDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FileDatabase::class.java,
                    "myteledrive.db"
                ).fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
