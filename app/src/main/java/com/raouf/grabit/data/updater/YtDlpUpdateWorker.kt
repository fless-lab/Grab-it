package com.raouf.grabit.data.updater

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.engine.UpdateOutcome
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Keeps yt-dlp current. The gate waits for running downloads to finish first. */
class YtDlpUpdateWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies { fun gate(): EngineGate }

    override suspend fun doWork(): Result {
        val gate = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).gate()
        return if (gate.update() == UpdateOutcome.FAILED) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK_NAME = "ytdlp_auto_update"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<YtDlpUpdateWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
