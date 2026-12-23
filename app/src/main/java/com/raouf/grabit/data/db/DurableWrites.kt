package com.raouf.grabit.data.db

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * By default a sudden power loss can undo the last writes. The engine deletes its work file as soon as a
 * download is recorded as finished, so losing that record would download everything again.
 */
object DurableWrites : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) = db.execSQL("PRAGMA synchronous=FULL")
}
