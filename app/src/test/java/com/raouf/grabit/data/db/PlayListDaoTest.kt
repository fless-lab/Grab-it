package com.raouf.grabit.data.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlayListDaoTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun file(id: Long, hidden: Boolean = false) =
        DownloadEntity(id = id, url = "u$id", title = "t$id", thumbnail = null, source = "OTHER", status = "COMPLETED", isHidden = hidden)

    @Test
    fun aListKeepsItsOrderAndNeverShowsHiddenFiles() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.playListDao()
        listOf(file(1), file(2), file(3), file(4, hidden = true)).forEach { db.downloadDao().insert(it) }
        val list = dao.create(PlayListEntity(name = "Evening"))
        listOf(3L, 1L, 4L, 2L, 1L).forEach { dao.add(list, it) } // 1 twice: kept once, at its first place
        suspend fun ids() = dao.observeItems(list).first().map { it.id }
        assertEquals(listOf(3L, 1L, 2L), ids())
        assertEquals(3, dao.observeAll().first().single().count)
        dao.swap(list, 1, 2)
        assertEquals(listOf(3L, 2L, 1L), ids())
        db.downloadDao().insert(file(9))
        dao.replace(2, 9)
        assertEquals(listOf(3L, 9L, 1L), ids())
        dao.forget(3)
        assertEquals(listOf(9L, 1L), ids())
        dao.delete(list)
        assertEquals(emptyList<PlayListSummary>(), dao.observeAll().first())
        assertEquals(emptyList<Long>(), ids())
        db.close()
    }

    @Test
    fun onlyPlayableVisibleFilesNotYetInTheListAreOffered() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.playListDao()
        fun ready(id: Long) = file(id).copy(filePath = "/f$id", completedAt = id)
        listOf(
            ready(1), ready(2), ready(3), ready(4).copy(isHidden = true), ready(5).copy(fileMissing = true), ready(6).copy(status = "PAUSED"), file(7),
        ).forEach { db.downloadDao().insert(it) }
        val list = dao.create(PlayListEntity(name = "Evening"))
        assertEquals(listOf(3L, 2L, 1L), dao.observeOthers(list).first().map { it.id })
        dao.addAll(list, listOf(2, 3))
        assertEquals(listOf(2L, 3L), dao.observeItems(list).first().map { it.id })
        assertEquals(listOf(1L), dao.observeOthers(list).first().map { it.id })
        db.close()
    }

    /** Built from the exported schema of the version people have today. */
    @Test
    fun updatingFromVersion7KeepsTheDownloads() = runBlocking {
        val schema = JSONObject(File("schemas/com.raouf.grabit.data.db.AppDatabase/7.json").readText()).getJSONObject("database")
        val callback = object : SupportSQLiteOpenHelper.Callback(7) {
            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) entities.getJSONObject(i).let {
                    db.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", it.getString("tableName")))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
                db.execSQL(
                    "INSERT INTO downloads(id,url,title,source,status,progress,isAudioOnly,quality,formatId,createdAt,isHidden,attempt,downloadedBytes,fileMissing) " +
                        "VALUES (5,'u','kept','OTHER','COMPLETED',1,0,'','best',1,0,0,0,0)",
                )
            }

            override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        FrameworkSQLiteOpenHelperFactory()
            .create(SupportSQLiteOpenHelper.Configuration.builder(ctx).name("old.db").callback(callback).build())
            .run { writableDatabase; close() }

        // Room checks every table against what the code expects when it opens
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "old.db").addMigrations(MIGRATION_7_8).build()
        assertEquals("kept", db.downloadDao().getById(5)?.title)
        val list = db.playListDao().create(PlayListEntity(name = "New"))
        db.playListDao().add(list, 5)
        assertEquals(1, db.playListDao().observeItems(list).first().size)
        db.close()
    }
}
