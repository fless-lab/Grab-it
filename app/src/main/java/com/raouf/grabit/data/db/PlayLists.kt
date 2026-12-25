package com.raouf.grabit.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** A list the user made to play files in the order they like. */
@Entity(tableName = "play_lists")
data class PlayListEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long = System.currentTimeMillis())

@Entity(tableName = "play_list_items", primaryKeys = ["listId", "downloadId"])
data class PlayListItemEntity(val listId: Long, val downloadId: Long, val position: Int)

data class PlayListSummary(val id: Long, val name: String, val count: Int, val thumbnail: String?)

/** Files moved to the Safe Zone leave every list from view, and come back with their place when taken out. */
@Dao
interface PlayListDao {

    @Query(
        "SELECT l.id, l.name, COUNT(d.id) AS count, MAX(COALESCE(d.thumbnail, CASE WHEN d.isAudioOnly = 0 AND d.fileMissing = 0 THEN d.filePath END)) AS thumbnail FROM play_lists l " +
            "LEFT JOIN play_list_items i ON i.listId = l.id " +
            "LEFT JOIN downloads d ON d.id = i.downloadId AND d.isHidden = 0 GROUP BY l.id ORDER BY l.createdAt DESC, l.id DESC",
    )
    fun observeAll(): Flow<List<PlayListSummary>>

    @Query("SELECT name FROM play_lists WHERE id = :id")
    fun observeName(id: Long): Flow<String?>

    @Query("SELECT d.* FROM downloads d JOIN play_list_items i ON i.downloadId = d.id WHERE i.listId = :id AND d.isHidden = 0 ORDER BY i.position")
    fun observeItems(id: Long): Flow<List<DownloadEntity>>

    @Insert
    suspend fun create(list: PlayListEntity): Long

    @Query("UPDATE play_lists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query(
        "INSERT OR IGNORE INTO play_list_items(listId, downloadId, position) " +
            "VALUES (:listId, :downloadId, (SELECT COALESCE(MAX(position), 0) + 1 FROM play_list_items WHERE listId = :listId))",
    )
    suspend fun add(listId: Long, downloadId: Long)

    /** In the order given, after what is already there. */
    @Transaction
    suspend fun addAll(listId: Long, downloadIds: List<Long>) = downloadIds.forEach { add(listId, it) }

    /** What can still be put in this list. */
    @Query(
        "SELECT * FROM downloads WHERE isHidden = 0 AND status = 'COMPLETED' AND fileMissing = 0 AND filePath IS NOT NULL " +
            "AND id NOT IN (SELECT downloadId FROM play_list_items WHERE listId = :id) ORDER BY completedAt DESC, id DESC",
    )
    fun observeOthers(id: Long): Flow<List<DownloadEntity>>

    @Query("DELETE FROM play_list_items WHERE listId = :listId AND downloadId = :downloadId")
    suspend fun remove(listId: Long, downloadId: Long)

    /** The file itself is gone: it leaves every list. */
    @Query("DELETE FROM play_list_items WHERE downloadId = :downloadId")
    suspend fun forget(downloadId: Long)

    /** The file was downloaded again: the new entry takes the old one's place. */
    @Query("UPDATE play_list_items SET downloadId = :newId WHERE downloadId = :oldId")
    suspend fun replace(oldId: Long, newId: Long)

    @Query("SELECT position FROM play_list_items WHERE listId = :listId AND downloadId = :downloadId")
    suspend fun positionOf(listId: Long, downloadId: Long): Int?

    @Query("UPDATE play_list_items SET position = :position WHERE listId = :listId AND downloadId = :downloadId")
    suspend fun place(listId: Long, downloadId: Long, position: Int)

    @Transaction
    suspend fun swap(listId: Long, a: Long, b: Long) {
        val first = positionOf(listId, a) ?: return
        val second = positionOf(listId, b) ?: return
        place(listId, a, second)
        place(listId, b, first)
    }

    @Query("DELETE FROM play_list_items WHERE listId = :id")
    suspend fun clear(id: Long)

    @Query("DELETE FROM play_lists WHERE id = :id")
    suspend fun deleteList(id: Long)

    @Transaction
    suspend fun delete(id: Long) {
        clear(id)
        deleteList(id)
    }
}
