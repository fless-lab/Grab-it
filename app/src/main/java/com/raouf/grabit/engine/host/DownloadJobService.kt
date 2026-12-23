package com.raouf.grabit.engine.host

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import androidx.annotation.RequiresApi
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.model.DrainResult
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Android 14+: a user-initiated job has no short time limit and waits for the network by itself. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@AndroidEntryPoint
class DownloadJobService : JobService() {

    @Inject lateinit var host: EngineHost
    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var notifications: EngineNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartJob(params: JobParameters): Boolean {
        setNotification(
            params, EngineNotifications.SUMMARY_ID, notifications.starting(), JOB_END_NOTIFICATION_POLICY_REMOVE,
        )
        scope.launch {
            val result = host.run()
            if (result != DrainResult.STOPPED) jobFinished(params, result == DrainResult.WAITING_CONSTRAINT)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val networkLost = params.stopReason == JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY
        // Not in [scope]: Android destroys this service right after, which would cancel the bookkeeping.
        CoroutineScope(Dispatchers.Default).launch { engine.stopAllForSystem(networkLost) }
        return params.stopReason != JobParameters.STOP_REASON_USER
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
