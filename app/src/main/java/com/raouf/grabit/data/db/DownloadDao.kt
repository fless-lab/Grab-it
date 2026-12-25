package com.raouf.grabit.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads WHERE isHidden = 0 ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    /** Includes hidden downloads: never show their titles outside the Safe Zone. */
    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED','EXTRACTING','DOWNLOADING','POST_PROCESSING','FINALIZING','PAUSED','WAITING') ORDER BY createdAt DESC")
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE isHidden = 1 ORDER BY createdAt DESC")
    fun observeHidden(): Flow<List<DownloadEntity>>

    @Query("UPDATE downloads SET isHidden = 1 WHERE id = :id")
    suspend fun hide(id: Long)

    @Query("UPDATE downloads SET isHidden = 0 WHERE id = :id")
    suspend fun unhide(id: Long)

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC, id ASC")
    suspend fun getQueued(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    /** All or nothing, in one disk write. */
    @Insert
    suspend fun insertAll(entities: List<DownloadEntity>): List<Long>

    @Query("SELECT COUNT(*) FROM downloads WHERE filePath = :path")
    suspend fun countByPath(path: String): Int

    @Query("UPDATE downloads SET status = 'COMPLETED', progress = 1.0, filePath = :path, fileSize = :size, completedAt = :time WHERE id = :id")
    suspend fun markCompleted(id: Long, path: String, size: Long, time: Long = System.currentTimeMillis())

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'COMPLETED'")
    suspend fun completedCount(): Int

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM downloads WHERE status = 'COMPLETED'")
    suspend fun totalDownloadedBytes(): Long

    @Query("UPDATE downloads SET status = :status, waitReason = :waitReason, errorKind = :errorKind, errorMessage = :errorMessage WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, waitReason: String?, errorKind: String?, errorMessage: String?)

    @Query("UPDATE downloads SET downloadedBytes = :downloaded, totalBytes = :total, progress = :progress WHERE id = :id")
    suspend fun setBytes(id: Long, downloaded: Long, total: Long?, progress: Float)

    @Query("UPDATE downloads SET workDir = :dir WHERE id = :id")
    suspend fun setWorkDir(id: Long, dir: String)

    @Query("UPDATE downloads SET attempt = attempt + 1 WHERE id = :id")
    suspend fun incrementAttempt(id: Long)

    @Query("UPDATE downloads SET attempt = 0 WHERE id = :id")
    suspend fun resetAttempt(id: Long)

    @Query("UPDATE downloads SET nextRetryAt = :at WHERE id = :id")
    suspend fun setNextRetryAt(id: Long, at: Long?)

    @Query("SELECT * FROM downloads WHERE status IN (:statuses) ORDER BY createdAt ASC")
    suspend fun getByStatuses(statuses: List<String>): List<DownloadEntity>

    @Query("SELECT * FROM downloads")
    suspend fun getAll(): List<DownloadEntity>

    @Query("UPDATE downloads SET fileSize = :size WHERE id = :id")
    suspend fun setFileSize(id: Long, size: Long)

    @Query("UPDATE downloads SET fileMissing = :missing WHERE id = :id")
    suspend fun setFileMissing(id: Long, missing: Boolean)

    @Query("UPDATE downloads SET formatId = :formatId, quality = :quality, isAudioOnly = :isAudioOnly WHERE id = :id")
    suspend fun setKind(id: Long, formatId: String, quality: String, isAudioOnly: Boolean)

    @Query("UPDATE downloads SET title = :title, thumbnail = :thumbnail WHERE id = :id")
    suspend fun setInfo(id: Long, title: String, thumbnail: String?)

    @Query("UPDATE downloads SET formatId = :formatId WHERE id = :id")
    suspend fun setFormatId(id: Long, formatId: String)

    /** Downloads that still need the account they were started with. */
    @Query("SELECT COUNT(*) FROM downloads WHERE cookiesPath IS NOT NULL AND status != 'COMPLETED'")
    suspend fun countNeedingAccount(): Int
}
