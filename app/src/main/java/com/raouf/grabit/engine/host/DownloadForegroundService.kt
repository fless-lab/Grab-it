package com.raouf.grabit.engine.host

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.model.ConnectivityChecker
import com.raouf.grabit.engine.model.DrainResult
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Android 8 to 13. Stays alive while downloads wait for the network. */
@AndroidEntryPoint
class DownloadForegroundService : Service() {

    @Inject lateinit var host: EngineHost
    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var connectivity: ConnectivityChecker
    @Inject lateinit var notifications: EngineNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, EngineNotifications.SUMMARY_ID, notifications.starting(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        scope.launch {
            while (host.run() == DrainResult.WAITING_CONSTRAINT) {
                notifications.showWaiting()
                withTimeoutOrNull(RECHECK_MS) { connectivity.changes.first() }
            }
            stopSelf(startId)
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        CoroutineScope(Dispatchers.Default).launch {
            engine.stopAllForSystem()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        // Covers waits that no network event ends, such as low storage.
        const val RECHECK_MS = 60_000L
    }
}
