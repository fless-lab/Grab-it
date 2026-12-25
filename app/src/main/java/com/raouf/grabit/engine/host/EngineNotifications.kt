package com.raouf.grabit.engine.host

import com.raouf.grabit.ui.formatBytes
import com.raouf.grabit.plural
import com.raouf.grabit.str
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
        nameChannels()
    }

    /** Doing it again only changes the names, after a change of language. */
    private fun nameChannels() {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ACTIVE, str(R.string.downloads_in_progress), NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULTS, str(R.string.finished_downloads), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun starting(): Notification = summary(str(R.string.preparing_downloads))

    fun showWaiting() = post(SUMMARY_ID, summary(str(R.string.waiting_for_the_network_or_free)))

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
                    val waiting = if (queued > 0) plural(R.plurals.queued, queued) else null
                    post(SUMMARY_ID, summary(listOfNotNull(plural(R.plurals.downloading, running.size), waiting).joinToString(", ")))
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
            val heading = plural(R.plurals.downloads_complete, count)
            post(COMPLETED_ID, result(heading, title).build())
        } else {
            post(
                resultId(item.id),
                result(str(R.string.couldnt_download_x, title), errorMessage(item.errorKind))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(errorMessage(item.errorKind)))
                    .addAction(R.drawable.ic_download, str(R.string.retry), action(EngineActionReceiver.RETRY, item.id))
                    .build(),
            )
        }
    }

    fun onAppOpened() {
        nameChannels()
        completedSinceOpened.set(0)
        manager.cancel(COMPLETED_ID)
    }

    fun showResumePrompt() = post(RESUME_ID, result(str(R.string.downloads_are_paused), str(R.string.tap_to_resume_them)).build())

    fun clearResumePrompt() = manager.cancel(RESUME_ID)

    fun clearResult(id: Long) = manager.cancel(resultId(id))

    private fun displayTitle(row: DownloadEntity) = if (row.isHidden) str(R.string.private_download) else row.title

    private fun summary(text: String): Notification = NotificationCompat.Builder(ctx, CHANNEL_ACTIVE)
        .setSmallIcon(R.drawable.ic_grabit)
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
            DownloadStatus.EXTRACTING.name -> str(R.string.getting_the_link_ready)
            DownloadStatus.POST_PROCESSING.name -> str(R.string.assembling_the_file)
            DownloadStatus.FINALIZING.name -> str(R.string.saving_at, str(R.string.percent, (fraction * 100).toInt()))
            else -> listOfNotNull(
                str(R.string.percent, (fraction * 100).toInt()),
                live?.speedBytesPerSec?.let { str(R.string.per_second, formatBytes(it)) },
            ).joinToString(", ")
        }
        val indeterminate = row.status == DownloadStatus.EXTRACTING.name || row.status == DownloadStatus.POST_PROCESSING.name
        return NotificationCompat.Builder(ctx, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_grabit)
            .setContentTitle(displayTitle(row))
            .setContentText(stage)
            .setProgress(100, (fraction * 100).toInt(), indeterminate)
            .setContentIntent(openApp())
            .setGroup(GROUP)
            .setSortKey("%019d".format(row.id))
            .setOngoing(true)
            .setSilent(true)
            .addAction(R.drawable.ic_pip_pause, str(R.string.pause), action(EngineActionReceiver.PAUSE, row.id))
            .addAction(R.drawable.ic_download, str(R.string.cancel), action(EngineActionReceiver.CANCEL, row.id))
            .build()
    }

    private fun result(title: String, text: String) = NotificationCompat.Builder(ctx, CHANNEL_RESULTS)
        .setSmallIcon(R.drawable.ic_grabit)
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
