package com.raouf.grabit.ui.components

import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.engine.model.WaitReason
import com.raouf.grabit.ui.formatBytes
import com.raouf.grabit.ui.formatDuration

enum class StatusTone { NEUTRAL, ACTIVE, WARNING, ERROR }

/** [fraction] is null when there is no bar to show, and negative when progress is unknown. */
data class StatusLine(val text: String, val tone: StatusTone, val trailing: String? = null, val fraction: Float? = null)

const val UNKNOWN_FRACTION = -1f

fun statusLine(download: Download, live: LiveProgress?, now: Long): StatusLine {
    val fraction = (live?.fraction ?: download.progress).coerceIn(0f, 1f)
    val percent = "${(fraction * 100).toInt()}%"
    val partial = fraction.takeIf { it > 0f }
    return when (download.status) {
        DownloadStatus.QUEUED ->
            if ((download.nextRetryAt ?: 0L) > now) StatusLine("Trying again shortly", StatusTone.WARNING, fraction = partial)
            else StatusLine("In queue", StatusTone.NEUTRAL, fraction = partial)
        DownloadStatus.EXTRACTING -> StatusLine("Getting the link ready", StatusTone.ACTIVE, fraction = UNKNOWN_FRACTION)
        DownloadStatus.DOWNLOADING -> {
            val total = live?.totalBytes ?: download.totalBytes
            val done = live?.downloadedBytes ?: download.downloadedBytes
            if (total == null && fraction == 0f && done == 0L) return StatusLine("Starting", StatusTone.ACTIVE, fraction = UNKNOWN_FRACTION)
            val parts = listOfNotNull(
                if (total != null || fraction > 0f) percent else formatBytes(done),
                live?.speedBytesPerSec?.takeIf { it > 0 }?.let { "${formatBytes(it)}/s" },
            )
            StatusLine(
                parts.joinToString(" at "), StatusTone.ACTIVE,
                trailing = live?.etaSeconds?.takeIf { it > 0 }?.let { "${formatDuration(it)} left" },
                fraction = if (total != null || fraction > 0f) fraction else UNKNOWN_FRACTION,
            )
        }
        DownloadStatus.POST_PROCESSING -> StatusLine("Assembling the file", StatusTone.ACTIVE, fraction = UNKNOWN_FRACTION)
        DownloadStatus.FINALIZING -> StatusLine("Saving to your folder", StatusTone.ACTIVE, percent, fraction)
        DownloadStatus.PAUSED ->
            StatusLine(if (partial != null) "Paused at $percent" else "Paused", StatusTone.NEUTRAL, fraction = partial)
        DownloadStatus.WAITING -> StatusLine(
            when (download.waitReason) {
                WaitReason.WIFI.name -> "Waiting for Wi-Fi. Starts by itself."
                WaitReason.STORAGE.name -> "Not enough free space on this phone"
                else -> "Waiting for a connection. Starts by itself."
            },
            StatusTone.WARNING, fraction = partial,
        )
        DownloadStatus.FAILED -> StatusLine(errorMessage(download.errorKind), StatusTone.ERROR)
        DownloadStatus.COMPLETED ->
            if (download.fileMissing) StatusLine("File moved or deleted", StatusTone.WARNING)
            else StatusLine(download.fileSize?.let(::formatBytes) ?: "Done", StatusTone.NEUTRAL)
    }
}
