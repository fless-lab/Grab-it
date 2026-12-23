package com.raouf.grabit.domain.model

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
)

data class PlaylistEntry(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val duration: Long?,
)

private val link = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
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

fun isPlaylistUrl(url: String): Boolean =
    listOf("playlist?list=", "&list=", "/sets/").any { it in url.lowercase() }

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
