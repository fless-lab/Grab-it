package com.raouf.grabit.di

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import com.raouf.grabit.data.updater.AppUpdater
import com.raouf.grabit.data.updater.AndroidApkFiles
import com.raouf.grabit.data.updater.AppUpdateChecker
import com.raouf.grabit.BuildConfig
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Singleton
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.engine.torrent.TorrentEngine
import com.raouf.grabit.engine.torrent.TorrentBackend
import com.raouf.grabit.engine.direct.DirectBackend
import com.raouf.grabit.engine.BootId
import android.content.Context
import android.provider.Settings
import com.raouf.grabit.engine.AndroidPhoneState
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
import com.raouf.grabit.engine.model.PhoneState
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
    @Binds fun connectivity(impl: AndroidPhoneState): PhoneState
    @Binds fun settings(impl: PrefsEngineSettings): EngineSettings
    @Binds fun outcomes(impl: EngineNotifications): DownloadOutcomes

    companion object {
        /** Tried in order; the media backend accepts any web link, so it stays last. */
        @Provides
        fun backends(torrent: TorrentBackend, direct: DirectBackend, media: MediaBackend): List<DownloadBackend> = listOf(torrent, direct, media)

        @Provides
        @Singleton
        fun torrents(@ApplicationContext ctx: Context, boot: BootId, prefs: UserPreferences): TorrentEngine =
            TorrentEngine(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "torrents"), boot, { prefs.torrentUpload.first() })

        @Provides
        @Singleton
        fun appUpdater(checker: AppUpdateChecker, prefs: UserPreferences, files: AndroidApkFiles, clock: Clock): AppUpdater =
            AppUpdater(BuildConfig.VERSION_NAME, checker::check, prefs, files, clock, CoroutineScope(SupervisorJob() + Dispatchers.Default))

        @Provides
        fun clock(): Clock = Clock { System.currentTimeMillis() }

        @Provides
        fun freeSpace(@ApplicationContext ctx: Context): FreeSpace =
            FreeSpace { DownloadEngine.workRoot(ctx).apply { mkdirs() }.usableSpace }

        @Provides
        fun bootId(@ApplicationContext ctx: Context): BootId =
            BootId { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0).toString() }

        @Provides
        fun partialGuard(boot: BootId): PartialGuard = PartialGuard(boot)

        @Provides
        fun jsRuntime(): JsRuntimeProvider = JsRuntimeProvider { null }
    }
}
