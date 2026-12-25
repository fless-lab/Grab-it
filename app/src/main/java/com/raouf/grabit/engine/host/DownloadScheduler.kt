package com.raouf.grabit.engine.host

import com.raouf.grabit.engine.model.PhoneState
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.engine.model.EngineSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Makes sure something keeps the process alive while there are downloads to run. */
@Singleton
class DownloadScheduler @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val host: EngineHost,
    private val settings: EngineSettings,
    private val notifications: EngineNotifications,
    private val phone: PhoneState,
) {
    /** Call after queueing work, from a visible screen: Android refuses most background starts. */
    suspend fun kick() {
        if (!host.isRunning && dao.getByStatuses(pending).isNotEmpty()) startHost()
    }

    /** What the user allows changed: what the job requires has to follow. */
    suspend fun onRulesChanged() {
        engine.onConditionsChanged()
        if (dao.getByStatuses(pending).isNotEmpty()) startHost()
    }

    private suspend fun startHost() {
        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                scheduleJob(settings.wifiOnly(), settings.chargingOnly() && !phone.isPluggedIn())
            } else {
                ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadForegroundService::class.java))
                true
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android refused to start downloads from the background", e)
            false
        }
        if (started) notifications.clearResumePrompt() else notifications.showResumePrompt()
    }

    // No size estimate: JobScheduler never starts jobs whose estimate looks too large for the current link.
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun scheduleJob(wifiOnly: Boolean, waitForCharger: Boolean): Boolean {
        val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, DownloadJobService::class.java))
            .setUserInitiated(true)
            .setPersisted(true)
            // The default doubles up to 5 hours, far too long after space was freed
            .setBackoffCriteria(10_000L, JobInfo.BACKOFF_POLICY_LINEAR)
            // Android only counts the phone as charging some minutes after it is plugged in
            .setRequiresCharging(waitForCharger)
            .setRequiredNetworkType(if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .build()
        return ctx.getSystemService(JobScheduler::class.java).schedule(job) == JobScheduler.RESULT_SUCCESS
    }

    companion object {
        const val JOB_ID = 4242
        private const val TAG = "DownloadScheduler"
        private val pending = DownloadStatus.entries.map { it.name } -
            setOf(DownloadStatus.PAUSED.name, DownloadStatus.COMPLETED.name, DownloadStatus.FAILED.name)
    }
}
