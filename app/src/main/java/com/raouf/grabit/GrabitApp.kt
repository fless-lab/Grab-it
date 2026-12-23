package com.raouf.grabit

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
class GrabitApp : Application() {

    @Inject lateinit var appLock: AppLock
    @Inject lateinit var gate: EngineGate
    @Inject lateinit var reconciler: Reconciler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(appLock)
        appScope.launch { gate.init() }
        appScope.launch { reconciler.reconcile() }
        YtDlpUpdateWorker.schedule(this)
    }
}
