package com.raouf.grabit.watch

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor

/** A video as its site sends it: one address, or the picture and the sound apart. */
data class OnlineStream(val tracks: List<Track>) {
    data class Track(val url: String, val headers: Map<String, String>, val playlist: Boolean)
}

/** Opens [PARTS] and [SITE] on top of the ordinary files and links. */
@OptIn(UnstableApi::class)
internal class WatchSources(
    private val context: Context,
    private val usual: MediaSource.Factory = DefaultMediaSourceFactory(context),
) : MediaSource.Factory by usual {

    var parts: WatchParts? = null
    var site: OnlineStream? = null

    override fun createMediaSource(item: MediaItem): MediaSource {
        val config = item.localConfiguration
        val sources = when (config?.uri) {
            PARTS -> parts?.all.orEmpty().map { part ->
                ProgressiveMediaSource.Factory({ GrowingDataSource(part.file) }, part.extractors()).createMediaSource(item)
            }
            SITE -> site?.tracks.orEmpty().map { it.source(item) }
            else -> emptyList()
        }
        if (sources.isEmpty()) return usual.createMediaSource(item)
        val all = sources + config?.subtitleConfigurations.orEmpty().map(::subtitles)
        return if (all.size == 1) all.single() else MergingMediaSource(*all.toTypedArray())
    }

    private fun OnlineStream.Track.source(item: MediaItem): MediaSource {
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers)
        headers.entries.find { it.key.equals("User-Agent", ignoreCase = true) }?.let { http.setUserAgent(it.value) }
        val here = item.buildUpon().setUri(url).build()
        return if (playlist) HlsMediaSource.Factory(http as DataSource.Factory).createMediaSource(here)
        else ProgressiveMediaSource.Factory(http, DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)).createMediaSource(here)
    }

    private fun subtitles(file: MediaItem.SubtitleConfiguration): MediaSource {
        val format = Format.Builder().setSampleMimeType(file.mimeType).setLanguage(file.language).setSelectionFlags(file.selectionFlags)
            .setRoleFlags(file.roleFlags).setLabel(file.label).setId(file.id).build()
        val reader = ExtractorsFactory { arrayOf(SubtitleExtractor(DefaultSubtitleParserFactory().create(format), format)) }
        return ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context), reader).createMediaSource(MediaItem.fromUri(file.uri))
    }

    companion object {
        /** What has arrived of a download in progress. */
        val PARTS: Uri = Uri.parse("grabit://parts")

        /** Straight from the site. */
        val SITE: Uri = Uri.parse("grabit://site")
    }
}
