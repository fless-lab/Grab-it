package com.raouf.grabit.engine.host

import kotlinx.coroutines.flow.merge
import android.util.Log
import android.os.PowerManager
import android.net.wifi.WifiManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.model.PhoneState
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
    @Inject lateinit var phone: PhoneState
    @Inject lateinit var notifications: EngineNotifications
    @Inject lateinit var hoursAlarm: HoursAlarm

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this, EngineNotifications.SUMMARY_ID, notifications.starting(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (e: IllegalStateException) {
            Log.w("DownloadService", "Android refused to restart downloads from the background", e)
            notifications.showResumePrompt()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        scope.launch {
            while (awake { host.run() } == DrainResult.WAITING_CONSTRAINT) {
                notifications.showWaiting()
                hoursAlarm.set()
                withTimeoutOrNull(RECHECK_MS) { merge(phone.changes, hoursAlarm.rings).first() }
            }
            stopSelf(startId)
        }
        return START_STICKY
    }

    /** A foreground service alone does not keep the processor and Wi-Fi running once the screen is off. */
    @Suppress("DEPRECATION")
    private suspend fun <T> awake(block: suspend () -> T): T {
        val cpu = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "grabit:downloads")
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "grabit:downloads")
        cpu.acquire()
        wifi.acquire()
        try {
            return block()
        } finally {
            wifi.release()
            cpu.release()
        }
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
