package com.raouf.grabit.engine.host

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.raouf.grabit.MainActivity
import com.raouf.grabit.R
import com.raouf.grabit.data.db.DownloadDao
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.DownloadOutcomes
import com.raouf.grabit.engine.model.LiveProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Silent notifications: one line per running download, plus results. Hidden downloads never show their title. */
@Singleton
class EngineNotifications @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val dao: DownloadDao,
) : DownloadOutcomes {

    private val manager = NotificationManagerCompat.from(ctx)
    private val completedSinceOpened = AtomicInteger()

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ACTIVE, "Downloads in progress", NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULTS, "Finished downloads", NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun starting(): Notification = summary("Preparing downloads…")

    fun showWaiting() = post(SUMMARY_ID, summary("Waiting for the network or free space"))

    /** Keeps the progress notifications up to date until cancelled. */
    suspend fun showActive(progress: Flow<Map<Long, LiveProgress>>) {
        var shown = emptySet<Int>()
        try {
            combine(dao.observeActive(), progress) { rows, live -> rows to live }.conflate().collect { (rows, live) ->
                val running = rows.filter { it.status in runningStatuses }
                running.forEach { post(childId(it.id), child(it, live[it.id])) }
                val ids = running.map { childId(it.id) }.toSet()
                (shown - ids).forEach(manager::cancel)
                shown = ids
                val queued = rows.count { it.status == DownloadStatus.QUEUED.name }
                if (running.isNotEmpty()) {
                    val suffix = if (queued > 0) " · $queued queued" else ""
                    post(SUMMARY_ID, summary("${running.size} downloading$suffix"))
                }
                delay(REFRESH_MS)
            }
        } finally {
            shown.forEach(manager::cancel)
        }
    }

    override suspend fun onFinished(item: DownloadEntity) {
        val title = displayTitle(item)
        if (item.status == DownloadStatus.COMPLETED.name) {
            val count = completedSinceOpened.incrementAndGet()
            val heading = if (count == 1) "Download complete" else "$count downloads complete"
            post(COMPLETED_ID, result(heading, title).build())
        } else {
            post(
                resultId(item.id),
                result("Couldn't download $title", errorMessage(item.errorKind))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(errorMessage(item.errorKind)))
                    .addAction(R.drawable.ic_download, "Retry", action(EngineActionReceiver.RETRY, item.id))
                    .build(),
            )
        }
    }

    fun onAppOpened() {
        completedSinceOpened.set(0)
        manager.cancel(COMPLETED_ID)
    }

    fun showResumePrompt() = post(RESUME_ID, result("Downloads are paused", "Tap to resume them").build())

    fun clearResumePrompt() = manager.cancel(RESUME_ID)

    fun clearResult(id: Long) = manager.cancel(resultId(id))

    private fun displayTitle(row: DownloadEntity) = if (row.isHidden) "Private download" else row.title

    private fun summary(text: String): Notification = NotificationCompat.Builder(ctx, CHANNEL_ACTIVE)
        .setSmallIcon(R.drawable.ic_download)
        .setContentTitle("Grab'it")
        .setContentText(text)
        .setContentIntent(openApp())
        .setGroup(GROUP)
        .setGroupSummary(true)
        .setOngoing(true)
        .setSilent(true)
        .build()

    private fun child(row: DownloadEntity, live: LiveProgress?): Notification {
        val fraction = live?.fraction ?: row.progress
        val stage = when (row.status) {
            DownloadStatus.EXTRACTING.name -> "Getting the link ready…"
            DownloadStatus.POST_PROCESSING.name -> "Assembling the file…"
            DownloadStatus.FINALIZING.name -> "Saving · ${(fraction * 100).toInt()}%"
            else -> listOfNotNull(
                "${(fraction * 100).toInt()}%",
                live?.speedBytesPerSec?.let { "${Formatter.formatShortFileSize(ctx, it)}/s" },
            ).joinToString(" · ")
        }
        val indeterminate = row.status == DownloadStatus.EXTRACTING.name || row.status == DownloadStatus.POST_PROCESSING.name
        return NotificationCompat.Builder(ctx, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(displayTitle(row))
            .setContentText(stage)
            .setProgress(100, (fraction * 100).toInt(), indeterminate)
            .setContentIntent(openApp())
            .setGroup(GROUP)
            .setSortKey("%019d".format(row.id))
            .setOngoing(true)
            .setSilent(true)
            .addAction(R.drawable.ic_pip_pause, "Pause", action(EngineActionReceiver.PAUSE, row.id))
            .addAction(R.drawable.ic_download, "Cancel", action(EngineActionReceiver.CANCEL, row.id))
            .build()
    }

    private fun result(title: String, text: String) = NotificationCompat.Builder(ctx, CHANNEL_RESULTS)
        .setSmallIcon(R.drawable.ic_download)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(openApp())
        .setAutoCancel(true)
        .setSilent(true)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(name: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, childId(id),
        Intent(ctx, EngineActionReceiver::class.java).setAction(name).putExtra(EngineActionReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(id: Int, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) manager.notify(id, notification)
    }

    private fun childId(id: Long) = CHILD_BASE + id.toInt()

    /** Apart from [childId], which is cleared as soon as the download stops running. */
    private fun resultId(id: Long) = RESULT_BASE + id.toInt()

    companion object {
        const val SUMMARY_ID = 4242
        private const val COMPLETED_ID = 4243
        private const val RESUME_ID = 4244
        private const val CHILD_BASE = 100_000
        private const val RESULT_BASE = 1_000_000_000
        private const val CHANNEL_ACTIVE = "engine_active"
        private const val CHANNEL_RESULTS = "engine_results"
        private const val GROUP = "engine"
        private const val REFRESH_MS = 1_000L
        private val runningStatuses = setOf(
            DownloadStatus.EXTRACTING.name, DownloadStatus.DOWNLOADING.name,
            DownloadStatus.POST_PROCESSING.name, DownloadStatus.FINALIZING.name,
        )
    }
}
