package com.raouf.grabit.di

import android.content.Context
import android.provider.Settings
import com.raouf.grabit.engine.AndroidConnectivityChecker
import com.raouf.grabit.engine.AndroidFileAccess
import com.raouf.grabit.engine.DownloadBackend
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.EngineUpdater
import com.raouf.grabit.engine.FileAccess
import com.raouf.grabit.engine.FileFinalizer
import com.raouf.grabit.engine.Finalizer
import com.raouf.grabit.engine.MediaBackend
import com.raouf.grabit.engine.PartialGuard
import com.raouf.grabit.engine.PrefsEngineSettings
import com.raouf.grabit.engine.PrefsSaveOptions
import com.raouf.grabit.engine.SaveOptionsProvider
import com.raouf.grabit.engine.YoutubeDlRunner
import com.raouf.grabit.engine.YoutubeDlUpdater
import com.raouf.grabit.engine.BrowserSessions
import com.raouf.grabit.engine.SiteSessions
import com.raouf.grabit.engine.YtDlpRunner
import com.raouf.grabit.engine.host.EngineNotifications
import com.raouf.grabit.engine.model.Clock
import com.raouf.grabit.engine.model.ConnectivityChecker
import com.raouf.grabit.engine.model.DownloadOutcomes
import com.raouf.grabit.engine.model.EngineSettings
import com.raouf.grabit.engine.model.FreeSpace
import com.raouf.grabit.engine.model.JsRuntimeProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface EngineModule {

    @Binds fun sessions(impl: BrowserSessions): SiteSessions
    @Binds fun runner(impl: YoutubeDlRunner): YtDlpRunner
    @Binds fun updater(impl: YoutubeDlUpdater): EngineUpdater
    @Binds fun finalizer(impl: Finalizer): FileFinalizer
    @Binds fun fileAccess(impl: AndroidFileAccess): FileAccess
    @Binds fun saveOptions(impl: PrefsSaveOptions): SaveOptionsProvider
    @Binds fun connectivity(impl: AndroidConnectivityChecker): ConnectivityChecker
    @Binds fun settings(impl: PrefsEngineSettings): EngineSettings
    @Binds fun outcomes(impl: EngineNotifications): DownloadOutcomes

    companion object {
        /** Tried in order; the media backend accepts any web link, so it stays last. */
        @Provides
        fun backends(media: MediaBackend): List<DownloadBackend> = listOf(media)

        @Provides
        fun clock(): Clock = Clock { System.currentTimeMillis() }

        @Provides
        fun freeSpace(@ApplicationContext ctx: Context): FreeSpace =
            FreeSpace { DownloadEngine.workRoot(ctx).apply { mkdirs() }.usableSpace }

        @Provides
        fun partialGuard(@ApplicationContext ctx: Context): PartialGuard =
            PartialGuard({ Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0).toString() })

        @Provides
        fun jsRuntime(): JsRuntimeProvider = JsRuntimeProvider { null }
    }
}
