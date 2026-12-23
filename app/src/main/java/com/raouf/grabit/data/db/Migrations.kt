package com.raouf.grabit.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE downloads ADD COLUMN waitReason TEXT")
        db.execSQL("ALTER TABLE downloads ADD COLUMN errorKind TEXT")
        db.execSQL("ALTER TABLE downloads ADD COLUMN attempt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE downloads ADD COLUMN downloadedBytes INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE downloads ADD COLUMN totalBytes INTEGER")
        db.execSQL("ALTER TABLE downloads ADD COLUMN workDir TEXT")
        db.execSQL("ALTER TABLE downloads ADD COLUMN cookiesPath TEXT")
        db.execSQL("ALTER TABLE downloads ADD COLUMN userAgent TEXT")
        db.execSQL("ALTER TABLE downloads ADD COLUMN nextRetryAt INTEGER")
        db.execSQL("ALTER TABLE downloads ADD COLUMN fileMissing INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE downloads SET status='WAITING', waitReason='NETWORK' WHERE status='WAITING_NETWORK'")
        db.execSQL("UPDATE downloads SET status='QUEUED' WHERE status IN ('DOWNLOADING','EXTRACTING')")
        db.execSQL("UPDATE downloads SET filePath=NULL WHERE status!='COMPLETED'")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE downloads ADD COLUMN referer TEXT")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `play_lists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `play_list_items` (`listId` INTEGER NOT NULL, `downloadId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`listId`, `downloadId`))")
    }
}
