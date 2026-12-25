package com.raouf.grabit.ui.components

import com.raouf.grabit.str
import com.raouf.grabit.R
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.engine.model.WaitReason
import com.raouf.grabit.ui.formatBytes
import com.raouf.grabit.ui.formatTimeLeft

enum class StatusTone { NEUTRAL, ACTIVE, WARNING, ERROR }

/** [fraction] is null when there is no bar to show, and negative when progress is unknown. */
data class StatusLine(val text: String, val tone: StatusTone, val trailing: String? = null, val fraction: Float? = null)

const val UNKNOWN_FRACTION = -1f

fun statusLine(download: Download, live: LiveProgress?, now: Long): StatusLine {
    val fraction = (live?.fraction ?: download.progress).coerceIn(0f, 1f)
    val percent = str(R.string.percent, (fraction * 100).toInt())
    val partial = fraction.takeIf { it > 0f }
    return when (download.status) {
        DownloadStatus.QUEUED ->
            if ((download.nextRetryAt ?: 0L) > now) StatusLine(str(R.string.trying_again_shortly), StatusTone.WARNING, fraction = partial)
            else StatusLine(str(R.string.in_queue), StatusTone.NEUTRAL, fraction = partial)
        DownloadStatus.EXTRACTING -> StatusLine(str(R.string.getting_the_link_ready_2), StatusTone.ACTIVE, fraction = UNKNOWN_FRACTION)
        DownloadStatus.DOWNLOADING -> {
            val total = live?.totalBytes ?: download.totalBytes
            val done = live?.downloadedBytes ?: download.downloadedBytes
            if (total == null && fraction == 0f && done == 0L) return StatusLine(str(R.string.starting), StatusTone.ACTIVE, fraction = UNKNOWN_FRACTION)
            val parts = listOfNotNull(
                if (total != null || fraction > 0f) percent else formatBytes(done),
                live?.speedBytesPerSec?.takeIf { it > 0 }?.let { str(R.string.per_second, formatBytes(it)) },
            )
            StatusLine(
                if (parts.size == 2) str(R.string.speed_after_percent, parts[0], parts[1]) else parts[0], StatusTone.ACTIVE,
                trailing = live?.etaSeconds?.takeIf { it > 0 }?.let { str(R.string.time_left, formatTimeLeft(it)) },
                fraction = if (total != null || fraction > 0f) fraction else UNKNOWN_FRACTION,
            )
        }
        DownloadStatus.POST_PROCESSING -> StatusLine(str(R.string.assembling_the_file_2), StatusTone.ACTIVE, fraction = UNKNOWN_FRACTION)
        DownloadStatus.FINALIZING -> StatusLine(str(R.string.saving_to_your_folder), StatusTone.ACTIVE, percent, fraction)
        DownloadStatus.PAUSED ->
            StatusLine(if (partial != null) str(R.string.paused_at_x, percent) else str(R.string.paused), StatusTone.NEUTRAL, fraction = partial)
        DownloadStatus.WAITING -> StatusLine(
            when (download.waitReason) {
                WaitReason.WIFI.name -> str(R.string.waiting_for_wi_fi_starts_by)
                WaitReason.CHARGING.name -> str(R.string.waiting_for_the_charger)
                WaitReason.HOURS.name -> str(R.string.waiting_for_the_hours)
                WaitReason.STORAGE.name -> str(R.string.not_enough_free_space_on_this)
                else -> str(R.string.waiting_for_a_connection_starts_by)
            },
            StatusTone.WARNING, fraction = partial,
        )
        DownloadStatus.FAILED -> StatusLine(errorMessage(download.errorKind), StatusTone.ERROR)
        DownloadStatus.COMPLETED ->
            if (download.fileMissing) StatusLine(str(R.string.file_moved_or_deleted), StatusTone.WARNING)
            else StatusLine(download.fileSize?.takeIf { it > 0 }?.let(::formatBytes) ?: str(R.string.done), StatusTone.NEUTRAL)
    }
}
