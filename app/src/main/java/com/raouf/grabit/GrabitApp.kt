package com.raouf.grabit

import coil.decode.VideoFrameDecoder
import coil.ImageLoaderFactory
import coil.ImageLoader
import com.raouf.grabit.ui.lock.AppLock
import android.app.Application
import com.raouf.grabit.data.updater.YtDlpUpdateWorker
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.engine.Reconciler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class GrabitApp : Application(), ImageLoaderFactory {

    @Inject lateinit var appLock: AppLock
    @Inject lateinit var gate: EngineGate
    @Inject lateinit var reconciler: Reconciler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Videos without a picture of their own show one of their frames. */
    override fun newImageLoader() = ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.crossfade(150).build()

    override fun onCreate() {
        Words.start(this) // What Hilt creates already speaks
        super.onCreate()
        registerActivityLifecycleCallbacks(appLock)
        appScope.launch { gate.init() }
        appScope.launch { reconciler.reconcile() }
        YtDlpUpdateWorker.schedule(this)
    }
}
