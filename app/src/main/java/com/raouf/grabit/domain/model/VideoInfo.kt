package com.raouf.grabit.domain.model

import java.net.URI
import java.net.URISyntaxException

data class VideoInfo(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val duration: Long?,
    val uploader: String?,
    val source: VideoSource,
    val formats: List<VideoFormat>,
    val subtitleLanguages: List<String> = emptyList(),
    /** Set when the site only answered to the account signed in to in the browser. */
    val cookiesPath: String? = null,
    val userAgent: String? = null,
    val referer: String? = null,
    /** The page holds other videos: where to find them all. */
    val listUrl: String? = null,
)

data class VideoFormat(
    val formatId: String,
    val ext: String,
    val quality: String,
    val filesize: Long?,
    val isAudioOnly: Boolean,
)

data class PlaylistInfo(
    val title: String,
    val uploader: String?,
    val entries: List<PlaylistEntry>,
    /** The list goes on after these. */
    val more: Boolean = false,
)

data class PlaylistEntry(
    val url: String,
    /** The address when the list doesn't say: the download finds the name. */
    val title: String,
    val thumbnail: String?,
    val duration: Long?,
)

private val link = Regex("https?://\\S+|magnet:\\?\\S+", RegexOption.IGNORE_CASE)
private val bareLink = Regex("(www\\.\\S+\\.\\S+|[\\w-]+(\\.[\\w-]+)+/\\S*)", RegexOption.IGNORE_CASE)

/** The address inside a typed or pasted text, or null when it is words to search for. */
fun linkIn(text: String): String? =
    link.find(text)?.value ?: text.trim().takeIf { bareLink.matches(it) }?.let { "https://$it" }

data class SearchResult(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val duration: Long?,
    val author: String?,
    val views: Long?,
    val live: Boolean,
)

enum class SearchSite(val label: String, val prefix: String) { YOUTUBE("YouTube", "ytsearch"), SOUNDCLOUD("SoundCloud", "scsearch") }

private val channel = Regex("/(@[^/]+|(channel|c|user)/[^/]+)(/(featured|videos|shorts|streams)?)?")
private val listId = Regex("[?&]list=([\\w-]+)")
private val videoId = Regex("(?:[?&]v=|youtu\\.be/)([\\w-]+)")
private val setOfTrack = Regex("[?&]in=([\\w/-]+/sets/[\\w-]+)")

/** The host without what changes nothing, and the path. */
private fun placeOf(url: String): Pair<String, String>? {
    val uri = try { URI(url.substringBefore('?').substringBefore('#')) } catch (_: URISyntaxException) { return null }
    return (uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null) to uri.path.orEmpty()
}

/** A link to a list, an album or a channel rather than to one video. */
fun isPlaylistUrl(url: String): Boolean {
    val (host, path) = placeOf(url) ?: return false
    return when {
        host == "youtube.com" || host == "music.youtube.com" -> path.trimEnd('/') == "/playlist" || channel.matches(path)
        host == "soundcloud.com" -> "/sets/" in path
        host.endsWith(".bandcamp.com") -> path.startsWith("/album/")
        host == "dailymotion.com" -> path.startsWith("/playlist/")
        host == "vimeo.com" -> path.startsWith("/showcase/") || path.startsWith("/album/")
        host == "mixcloud.com" -> "/playlists/" in path
        else -> false
    }
}

/** The list a video's link says it was opened from. Lists only their owner can see are left out. */
fun listAround(url: String): String? {
    val (host, _) = placeOf(url) ?: return null
    if (host == "soundcloud.com") return setOfTrack.find(url)?.let { "https://soundcloud.com/${it.groupValues[1]}" }
    if (host != "youtube.com" && host != "music.youtube.com" && host != "youtu.be") return null
    val list = listId.find(url)?.groupValues?.get(1)?.takeIf { it != "WL" && it != "LL" } ?: return null
    // A mix only exists around its first video.
    if (!list.startsWith("RD")) return "https://www.youtube.com/playlist?list=$list"
    return videoId.find(url)?.let { "https://www.youtube.com/watch?v=${it.groupValues[1]}&list=$list" }
}

/** Where the videos of a list are: a channel's own page only has sections. */
fun videosOf(url: String): String {
    val (host, path) = placeOf(url) ?: return url
    val section = channel.matchEntire(path)?.takeIf { host == "youtube.com" } ?: return url
    return if (section.groupValues[4] in listOf("", "featured")) "https://www.youtube.com/${section.groupValues[1]}/videos" else url
}

enum class VideoSource(val displayName: String, val folder: String) {
    YOUTUBE("YouTube", "YouTube"),
    FACEBOOK("Facebook", "Facebook"),
    INSTAGRAM("Instagram", "Instagram"),
    TIKTOK("TikTok", "TikTok"),
    TWITTER("Twitter", "Twitter"),
    LINKEDIN("LinkedIn", "LinkedIn"),
    OTHER("Other", "Other");

    companion object {
        fun fromUrl(url: String): VideoSource = when {
            "youtube.com" in url || "youtu.be" in url -> YOUTUBE
            "facebook.com" in url || "fb.watch" in url -> FACEBOOK
            "instagram.com" in url -> INSTAGRAM
            "tiktok.com" in url -> TIKTOK
            "twitter.com" in url || "x.com" in url -> TWITTER
            "linkedin.com" in url -> LINKEDIN
            else -> OTHER
        }
    }
}
