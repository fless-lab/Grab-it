package com.raouf.grabit.watch

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class PlayingFrom { NOTHING, PARTS, SITE, FILE }

/** What the player's screen says about the download it plays. */
internal data class WatchView(
    val from: PlayingFrom = PlayingFrom.NOTHING,
    val percent: Int = 0,
    /** Nothing after this moment has arrived; null when everything has, or when it comes from the site. */
    val availableMs: Long? = null,
    /** The download isn't moving: paused, failed or waiting for something. */
    val stopped: Boolean = false,
    val siteFailed: Boolean = false,
)

/**
 * What should play instead of [now]; null to leave it. [availableMs] is how far the download goes: null when it can't be
 * played yet, [Long.MAX_VALUE] when all of it is there. [siteSlow]: the site doesn't send the video fast enough.
 */
internal fun nextSource(
    now: PlayingFrom, finished: Boolean, availableMs: Long?, positionMs: Long, siteReady: Boolean, siteFailed: Boolean, siteSlow: Boolean,
): PlayingFrom? = when {
    now == PlayingFrom.FILE || now == PlayingFrom.PARTS && !finished -> null
    finished -> PlayingFrom.FILE
    // Each change is a short interruption: only with enough ahead to be the last one before the end.
    now == PlayingFrom.SITE -> PlayingFrom.PARTS.takeIf {
        availableMs != null && availableMs - positionMs >= if (siteSlow) AHEAD_OF_SLOW_SITE_MS else AHEAD_OF_SITE_MS
    }
    availableMs != null && availableMs - positionMs >= AHEAD_TO_START_MS -> PlayingFrom.PARTS
    siteReady -> PlayingFrom.SITE
    siteFailed && availableMs != null && availableMs >= AHEAD_TO_START_MS -> PlayingFrom.PARTS
    else -> null
}

private const val AHEAD_TO_START_MS = 3_000L
private const val AHEAD_OF_SITE_MS = 45_000L
private const val AHEAD_OF_SLOW_SITE_MS = 10_000L

/**
 * Plays a download that isn't finished: what has arrived, or straight from the site while that isn't enough, and the
 * finished file as soon as there is one, always from the same moment.
 */
@OptIn(UnstableApi::class)
internal class DownloadWatch(
    private val player: ExoPlayer,
    private val sources: WatchSources,
    private val dir: File,
    private val download: suspend () -> Download?,
    /** Asks the site for the video; `true` when what was known about it no longer works. */
    private val site: suspend (Boolean) -> OnlineStream,
    /** The entry to play from an address. */
    private val item: (Uri, Download) -> MediaItem,
) : Player.Listener {

    var view by mutableStateOf(WatchView())
        private set

    private var from = PlayingFrom.NOTHING
    private var parts: WatchParts? = null
    private var impossible = false
    private var partsFailures = 0
    private var siteJob: Job? = null
    private var siteFailures = 0
    private var position = 0L
    private var started = false
    private var beforeShow: (MediaItem) -> Unit = {}

    /** Returns the finished download once it plays from its own file, or null when it was deleted. */
    suspend fun run(startMs: Long, beforeShow: (MediaItem) -> Unit = {}): Download? = coroutineScope {
        position = startMs
        this@DownloadWatch.beforeShow = beforeShow
        player.addListener(this@DownloadWatch)
        try {
            follow()
        } finally {
            player.removeListener(this@DownloadWatch)
            siteJob?.cancel()
            withContext(Dispatchers.IO) { release() }
        }
    }

    private suspend fun CoroutineScope.follow(): Download? {
        var waited = 0L
        var stalled = 0L
        while (true) {
            val now = download() ?: return null
            val file = now.filePath.takeIf { now.status == DownloadStatus.COMPLETED }
            val ending = now.status == DownloadStatus.POST_PROCESSING || now.status == DownloadStatus.FINALIZING
            val stopped = now.status == DownloadStatus.PAUSED || now.status == DownloadStatus.FAILED || now.status == DownloadStatus.WAITING
            val available = withContext(Dispatchers.IO) { arrived(ending) }
            if (from != PlayingFrom.NOTHING) position = player.currentPosition

            stalled = if (from == PlayingFrom.SITE && player.playbackState == Player.STATE_BUFFERING) stalled + STEP_MS else 0
            val next = nextSource(
                from, file != null, available, position, sources.site != null, siteFailures >= SITE_TRIES, stalled >= STALLED_MS,
            )
            when (next) {
                PlayingFrom.FILE -> {
                    show(PlayingFrom.FILE, item(fileUri(file!!), now))
                    return now
                }
                PlayingFrom.PARTS -> {
                    if (available != Long.MAX_VALUE) position = position.coerceAtMost((available!! - EDGE_MS).coerceAtLeast(0))
                    sources.parts = parts
                    show(PlayingFrom.PARTS, item(WatchSources.PARTS, now))
                    siteJob?.cancel()
                }
                PlayingFrom.SITE -> show(PlayingFrom.SITE, item(WatchSources.SITE, now))
                else -> Unit
            }
            // The parts come first: they cost no more data. The end of a download is a matter of seconds.
            if (from == PlayingFrom.NOTHING && !ending && siteJob?.isActive != true && sources.site == null && siteFailures < SITE_TRIES &&
                (impossible || stopped || waited >= PATIENCE_MS)
            ) siteJob = launch { askSite() }

            view = WatchView(
                from, (now.progress * 100).toInt().coerceIn(0, 100),
                available.takeIf { from == PlayingFrom.PARTS && it != Long.MAX_VALUE }, stopped, siteFailures >= SITE_TRIES,
            )
            delay(STEP_MS)
            waited += STEP_MS
        }
    }

    private fun arrived(ending: Boolean): Long? {
        if (parts == null && !impossible) when (val opening = WatchParts.open(dir)) {
            is Opening.Ready -> parts = opening.parts
            Opening.Impossible -> impossible = true
            Opening.TooEarly -> Unit
        }
        val here = parts ?: return null
        if (ending) here.arrived()
        if (from != PlayingFrom.PARTS && here.all.any { it.file.lost }) {
            here.close()
            parts = null
            return null
        }
        return here.availableMs() ?: Long.MAX_VALUE
    }

    private suspend fun askSite() {
        try {
            sources.site = site(siteFailures > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The site gave no stream: ${e.message}")
            siteFailures++
        }
    }

    /** The user wants the site to be tried again. */
    fun retrySite() {
        siteFailures = 0
        sources.site = null
    }

    private fun show(source: PlayingFrom, item: MediaItem) {
        Log.d(TAG, "Playing from $source at $position ms")
        from = source
        val subtitles = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty()
        beforeShow(item)
        player.setMediaItem(item.buildUpon().setSubtitleConfigurations(subtitles).build(), position)
        player.prepare()
        if (!started) player.playWhenReady = true
        started = true
    }

    override fun onPlayerError(error: PlaybackException) {
        Log.w(TAG, "Playing from $from failed", error)
        position = player.currentPosition
        when (from) {
            PlayingFrom.PARTS -> {
                release()
                if (++partsFailures >= PARTS_TRIES) impossible = true
            }
            PlayingFrom.SITE -> {
                sources.site = null
                siteFailures++
            }
            else -> return
        }
        from = PlayingFrom.NOTHING
    }

    private fun release() {
        sources.parts = null
        parts?.close()
        parts = null
    }

    private companion object {
        const val TAG = "DownloadWatch"
        const val STEP_MS = 400L
        const val PATIENCE_MS = 2_400L
        const val STALLED_MS = 4_000L
        const val EDGE_MS = 5_000L
        const val SITE_TRIES = 2
        const val PARTS_TRIES = 3

        fun fileUri(path: String): Uri = if (path.startsWith("/")) Uri.fromFile(File(path)) else Uri.parse(path)
    }
}
