package com.raouf.grabit.ui.browser

import java.net.URI

data class FoundMedia(val url: String, val label: String)

/** Recognises the video and audio files that a page loads. */
object MediaFinder {

    private val types = mapOf(
        "m3u8" to "Stream", "mpd" to "Stream", "mp4" to "MP4 video", "webm" to "WebM video", "mov" to "MOV video",
        "m4v" to "MP4 video", "mkv" to "MKV video", "mp3" to "MP3 audio", "m4a" to "M4A audio", "ogg" to "OGG audio",
        "opus" to "Opus audio", "flac" to "FLAC audio", "wav" to "WAV audio",
    )

    /** These serve pieces of a video, which make no usable file. The page's own link does the job there. */
    private val pieces = listOf("googlevideo.com", "fbcdn.net", "cdninstagram.com")

    fun fromRequest(url: String): FoundMedia? {
        val path = parts(url)?.second ?: return null
        val label = types[path.substringAfterLast('/').substringAfterLast('.', "").lowercase()] ?: return null
        return FoundMedia(url, label)
    }

    /** An address taken from a player on the page: known to be media even without an extension. */
    fun fromPlayer(url: String): FoundMedia? = parts(url)?.let { fromRequest(url) ?: FoundMedia(url, "Video") }

    private fun parts(url: String): Pair<String, String>? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val uri = try { URI(url.substringBefore('?').substringBefore('#')) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (pieces.any { host == it || host.endsWith(".$it") }) return null
        return host to uri.path.orEmpty()
    }

    /** Returns the addresses of the players on the page as a JSON list. */
    const val SCRIPT = "(function(){var o=[];document.querySelectorAll('video,audio,video source,audio source')" +
        ".forEach(function(e){var u=e.currentSrc||e.src;if(u&&u.indexOf('http')===0&&o.indexOf(u)<0)o.push(u)});" +
        "return o.slice(0,20)})()"
}
