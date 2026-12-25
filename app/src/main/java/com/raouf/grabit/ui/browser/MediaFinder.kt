package com.raouf.grabit.ui.browser

import com.raouf.grabit.ui.browser.FoundMedia.Kind
import java.net.URI

/** [type] is the kind of file, like "MP4", when the address tells. */
data class FoundMedia(val url: String, val kind: Kind, val type: String = "") {
    enum class Kind { STREAM, VIDEO, AUDIO }
}

/** Recognises the video and audio files that a page loads. */
object MediaFinder {

    private val types = mapOf(
        "m3u8" to (Kind.STREAM to ""), "mpd" to (Kind.STREAM to ""), "mp4" to (Kind.VIDEO to "MP4"), "webm" to (Kind.VIDEO to "WebM"),
        "mov" to (Kind.VIDEO to "MOV"), "m4v" to (Kind.VIDEO to "MP4"), "mkv" to (Kind.VIDEO to "MKV"), "mp3" to (Kind.AUDIO to "MP3"),
        "m4a" to (Kind.AUDIO to "M4A"), "ogg" to (Kind.AUDIO to "OGG"), "opus" to (Kind.AUDIO to "Opus"), "flac" to (Kind.AUDIO to "FLAC"),
        "wav" to (Kind.AUDIO to "WAV"),
    )

    /** These serve pieces of a video, which make no usable file. The page's own link does the job there. */
    private val pieces = listOf("googlevideo.com", "fbcdn.net", "cdninstagram.com")

    fun fromRequest(url: String): FoundMedia? {
        val path = parts(url)?.second ?: return null
        val (kind, type) = types[path.substringAfterLast('/').substringAfterLast('.', "").lowercase()] ?: return null
        return FoundMedia(url, kind, type)
    }

    /** An address taken from a player on the page: known to be media even without an extension. */
    fun fromPlayer(url: String): FoundMedia? = parts(url)?.let { fromRequest(url) ?: FoundMedia(url, Kind.VIDEO) }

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
