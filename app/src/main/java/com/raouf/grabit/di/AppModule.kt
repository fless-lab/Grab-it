package com.raouf.grabit.di

import android.content.Context
import androidx.room.Room
import com.raouf.grabit.data.db.AppDatabase
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.db.DurableWrites
import com.raouf.grabit.data.db.MIGRATION_5_6
import com.raouf.grabit.data.db.MIGRATION_6_7
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "grabit.db")
            .addMigrations(MIGRATION_5_6, MIGRATION_6_7)
            .addCallback(DurableWrites)
            .build()

    @Provides
    fun provideDownloadDao(db: AppDatabase): DownloadDao = db.downloadDao()
}
