package com.raouf.grabit.data.downloader

import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.raouf.grabit.watch.OnlineStream
import com.raouf.grabit.domain.model.PlaylistEntry
import com.raouf.grabit.domain.model.PlaylistInfo
import com.raouf.grabit.domain.model.SearchResult
import com.raouf.grabit.domain.model.SearchSite
import com.raouf.grabit.domain.model.VideoFormat
import com.raouf.grabit.domain.model.VideoInfo
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.domain.model.listAround
import com.raouf.grabit.domain.model.videosOf
import com.raouf.grabit.engine.EngineGate
import com.raouf.grabit.engine.ErrorClassifier
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.engine.MediaInfoStore
import com.raouf.grabit.engine.SiteLinks
import com.raouf.grabit.engine.SiteSession
import com.raouf.grabit.engine.SiteSessions
import com.raouf.grabit.engine.YtDlpArgs
import com.raouf.grabit.engine.YtDlpRunner
import com.raouf.grabit.engine.model.EngineSettings
import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.JsRuntimeProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VideoExtractor @Inject constructor(
    private val runner: YtDlpRunner,
    private val gate: EngineGate,
    private val settings: EngineSettings,
    private val jsRuntime: JsRuntimeProvider,
    private val infos: MediaInfoStore,
    private val sessions: SiteSessions,
) {

    companion object {
        private const val TAG = "VideoExtractor"
        private const val CACHE_TTL_MS = 60 * 60 * 1000L // 1 hour
        private const val CACHE_MAX_SIZE = 20
        private const val LIST_LIMIT = 500
        /** What YouTube calls videos that can no longer be opened. */
        private val goneTitles = setOf("[Private video]", "[Deleted video]")

        private val cookieNotes = setOf("domain", "path", "expires", "secure", "httponly", "version", "max-age", "samesite", "comment")

        /** The picture leads when there are two addresses. */
        internal fun onlineStream(info: JsonObject): OnlineStream? {
            val video = info.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray?.firstOrNull { it.isJsonObject }?.asJsonObject ?: info
            val formats = video.get("requested_formats")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asJsonObject } ?: listOf(video)
            fun JsonObject.text(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString
            val tracks = formats.sortedBy { it.text("vcodec") == "none" }.map { format ->
                val headers = format.get("http_headers")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet().orEmpty()
                    .filter { it.value.isJsonPrimitive }.associate { it.key to it.value.asString }
                val cookies = format.text("cookies")?.split("; ")?.filter { it.substringBefore('=').lowercase() !in cookieNotes }?.joinToString("; ")
                OnlineStream.Track(
                    format.text("url") ?: return null, if (cookies.isNullOrEmpty()) headers else headers + ("Cookie" to cookies),
                    format.text("protocol").orEmpty().startsWith("m3u8"),
                )
            }
            return OnlineStream(tracks)
        }

        internal fun searchResults(found: JsonObject): List<SearchResult> =
            found.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty().filter { it.isJsonObject }.mapNotNull { element ->
                val entry = element.asJsonObject
                fun text(key: String) = entry.get(key)?.takeIf { it.isJsonPrimitive }?.asString
                fun number(key: String) = entry.get(key)?.takeIf { it.isJsonPrimitive }?.asDouble?.toLong()
                // SoundCloud gives an address for programs first; the page is the one to keep and share
                val url = text("url")?.takeIf { "://api." !in it } ?: text("webpage_url") ?: return@mapNotNull null
                SearchResult(
                    url = url,
                    title = text("title") ?: return@mapNotNull null,
                    thumbnail = entry.get("thumbnails")?.takeIf { it.isJsonArray }?.asJsonArray
                        ?.lastOrNull { it.isJsonObject }?.asJsonObject?.get("url")?.asString,
                    duration = number("duration"),
                    author = text("channel") ?: text("uploader"),
                    views = number("view_count"),
                    live = text("live_status") == "is_live",
                )
            }
    }

    private data class CacheEntry(val info: VideoInfo, val timestamp: Long)

    private val cache = object : LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean {
            return size > CACHE_MAX_SIZE
        }
    }

    suspend fun extract(url: String, forceRefresh: Boolean = false, referer: String? = null): VideoInfo = withContext(Dispatchers.IO) {
        // Check cache first
        if (!forceRefresh) {
            synchronized(cache) { cache[url] }?.let { entry ->
                if (System.currentTimeMillis() - entry.timestamp < CACHE_TTL_MS) {
                    return@withContext entry.info
                } else {
                    synchronized(cache) { cache.remove(url) }
                }
            }
        }

        suspend fun analyse(session: SiteSession?) = parseObject(
            ytDlp(
                YtDlpArgs.infoJson(
                    url, Formats.COMPAT_DEFAULT, false, !settings.maxQuality(), session?.cookiesPath, session?.userAgent,
                    jsRuntime.arg(), referer = referer, items = "1:2",
                ),
            ),
        )
        var session: SiteSession? = null
        val root = try {
            analyse(null).also { infos.save(url, it) }
        } catch (e: IOException) {
            if (!ErrorClassifier.asksToSignIn(e)) throw e
            session = sessions.open(url) ?: throw e
            analyse(session)
        }
        // Posts with several videos come back as a list; the first one is what gets downloaded.
        val json = root.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.firstOrNull { it.isJsonObject }?.asJsonObject ?: root

        val title = json.string("title") ?: "Untitled"
        val thumbnail = json.string("thumbnail")
        val duration = json.get("duration")?.takeIf { it.isJsonPrimitive }?.asDouble?.toLong()
        val uploader = json.string("uploader")
        val source = VideoSource.fromUrl(url)

        val formats = parseFormats(json, duration)
        val subtitleLangs = parseSubtitleLanguages(json)

        val info = VideoInfo(
            url = url,
            title = title,
            thumbnail = thumbnail,
            duration = duration,
            uploader = uploader,
            source = source,
            formats = formats,
            subtitleLanguages = subtitleLangs,
            cookiesPath = session?.cookiesPath,
            userAgent = session?.userAgent,
            referer = referer,
            listUrl = listAround(url) ?: url.takeIf { hasSeveralPages(root) },
        )

        // Cache the result
        synchronized(cache) { cache[url] = CacheEntry(info, System.currentTimeMillis()) }

        info
    }

    private fun parseSubtitleLanguages(json: JsonObject): List<String> {
        val langs = mutableSetOf<String>()
        // Manual subtitles (higher quality)
        json.get("subtitles")?.takeIf { it.isJsonObject }?.asJsonObject?.keySet()?.let { langs.addAll(it) }
        // Auto-generated captions
        json.get("automatic_captions")?.takeIf { it.isJsonObject }?.asJsonObject?.keySet()?.let { langs.addAll(it) }
        return langs.sorted()
    }

    private fun parseFormats(json: JsonObject, duration: Long?): List<VideoFormat> {
        val formatsArray = json.get("formats")?.takeIf { it.isJsonArray }?.asJsonArray
        if (formatsArray == null || formatsArray.size() == 0) {
            Log.w(TAG, "No formats array, using defaults")
            return defaultFormats()
        }

        // Parse raw format entries
        data class RawFormat(
            val height: Int,
            val filesize: Long?,
            val vcodec: String?,
            val acodec: String?,
            val tbr: Double?,
        )

        val rawFormats = formatsArray.mapNotNull { element ->
            try {
                val f = element.asJsonObject
                val vcodec = f.string("vcodec")
                val acodec = f.string("acodec")
                val height = f.get("height")?.takeIf { !it.isJsonNull }?.asNumber?.toInt()
                val filesize = f.get("filesize")?.takeIf { !it.isJsonNull }?.asNumber?.toLong()
                    ?: f.get("filesize_approx")?.takeIf { !it.isJsonNull }?.asNumber?.toLong()
                val tbr = f.get("tbr")?.takeIf { !it.isJsonNull }?.asNumber?.toDouble()

                RawFormat(
                    height = height ?: 0,
                    filesize = filesize,
                    vcodec = vcodec,
                    acodec = acodec,
                    tbr = tbr,
                )
            } catch (_: Exception) { null }
        }

        // Video formats: has video codec and height
        val videoFormats = rawFormats.filter {
            it.vcodec != null && it.vcodec != "none" && it.height > 0
        }

        // Audio-only formats
        val audioFormats = rawFormats.filter {
            (it.vcodec == null || it.vcodec == "none") && it.acodec != null && it.acodec != "none"
        }

        // Best audio size for combined estimation
        val bestAudio = audioFormats.maxByOrNull { it.filesize ?: it.tbr?.toLong() ?: 0 }
        val bestAudioSize = bestAudio?.filesize ?: estimateSize(bestAudio?.tbr, duration)

        // Find available resolutions
        val availableHeights = videoFormats.map { it.height }.distinct().sortedDescending()
        Log.d(TAG, "Available heights: $availableHeights")

        val result = mutableListOf<VideoFormat>()

        // Smart "Best" format: pick size from any format at max resolution
        val maxHeight = videoFormats.maxOfOrNull { it.height } ?: 0
        val bestTierFormats = videoFormats.filter { it.height >= maxHeight - 80 }
        val bestVideoSize = bestTierFormats.firstNotNullOfOrNull { it.filesize }
            ?: bestTierFormats.mapNotNull { estimateSize(it.tbr, duration) }.maxOrNull()
        val bestTotalSize = sumSizes(bestVideoSize, bestAudioSize)

        result.add(VideoFormat(
            formatId = Formats.COMPAT_DEFAULT,
            ext = "mp4",
            quality = "Best",
            filesize = bestTotalSize,
            isAudioOnly = false,
        ))

        // Per-resolution smart formats
        val tiers = listOf(2160 to "4K", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")
        val addedLabels = mutableSetOf<String>()

        for ((targetHeight, label) in tiers) {
            // Find all formats at or near this height
            val matching = videoFormats.filter { it.height in (targetHeight - 80)..targetHeight }
            if (matching.isEmpty()) continue

            if (label in addedLabels) continue
            addedLabels.add(label)

            // Pick size from the format with best data: prefer filesize, then tbr estimation
            val videoSize = matching.firstNotNullOfOrNull { it.filesize }
                ?: matching.mapNotNull { estimateSize(it.tbr, duration) }.maxOrNull()

            val totalSize = sumSizes(videoSize, bestAudioSize)

            result.add(VideoFormat(
                formatId = "bv*[height<=$targetHeight]+ba/b[height<=$targetHeight]",
                ext = "mp4",
                quality = label,
                filesize = totalSize,
                isAudioOnly = false,
            ))
        }

        // Audio formats
        val bestAudioFilesize = bestAudioSize ?: audioFormats.firstOrNull()?.filesize
        result.add(VideoFormat(
            formatId = Formats.AUDIO,
            ext = "mp3",
            quality = "Audio MP3",
            filesize = bestAudioFilesize,
            isAudioOnly = true,
        ))

        Log.d(TAG, "Parsed ${result.size} format options")
        return result
    }

    private fun estimateSize(tbrKbps: Double?, durationSec: Long?): Long? {
        if (tbrKbps == null || durationSec == null || durationSec <= 0) return null
        return (tbrKbps * 1000 / 8 * durationSec).toLong()
    }

    private fun sumSizes(a: Long?, b: Long?): Long? {
        if (a == null && b == null) return null
        return (a ?: 0) + (b ?: 0)
    }

    private fun defaultFormats(): List<VideoFormat> = listOf(
        VideoFormat(Formats.COMPAT_DEFAULT, "mp4", "Best", null, false),
        VideoFormat("bv*[height<=720]+ba/b[height<=720]", "mp4", "720p", null, false),
        VideoFormat("bv*[height<=480]+ba/b[height<=480]", "mp4", "480p", null, false),
        VideoFormat(Formats.AUDIO, "mp3", "Audio MP3", null, true),
    )

    /** Several videos, each with its own page; those of one post share theirs. */
    private fun hasSeveralPages(root: JsonObject): Boolean =
        root.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()
            .mapNotNull { entry -> entry.takeIf { it.isJsonObject }?.asJsonObject?.string("webpage_url") }.distinct().size > 1

    suspend fun extractPlaylist(url: String): PlaylistInfo = withContext(Dispatchers.IO) {
        val args = buildList {
            addAll(listOf("--flat-playlist", "-J", "--no-warnings", "--socket-timeout", "20", "--playlist-items", "1:${LIST_LIMIT + 1}"))
            jsRuntime.arg()?.let { addAll(listOf("--js-runtimes", it)) }
            addAll(listOf("--", videosOf(url)))
        }
        val playlist = parseObject(ytDlp(args))
        val entries = playlist.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()
            .filter { it.isJsonObject }
            .mapNotNull { element ->
                val entry = element.asJsonObject
                val videoUrl = entry.string("url")?.takeIf { "://api" !in it } ?: entry.string("webpage_url") ?: entry.string("url") ?: return@mapNotNull null
                val title = entry.string("title")
                if (title in goneTitles) return@mapNotNull null
                PlaylistEntry(
                    url = videoUrl,
                    title = title ?: videoUrl,
                    thumbnail = entry.string("thumbnail")
                        ?: entry.get("thumbnails")?.takeIf { it.isJsonArray }?.asJsonArray
                            ?.lastOrNull { it.isJsonObject }?.asJsonObject?.string("url"),
                    duration = entry.get("duration")?.takeIf { it.isJsonPrimitive }?.asDouble?.toLong(),
                )
            }
        if (entries.isEmpty()) throw IOException("No video found in this playlist")
        PlaylistInfo(playlist.string("title") ?: "Playlist", playlist.string("uploader"), entries.take(LIST_LIMIT), entries.size > LIST_LIMIT)
    }

    suspend fun search(words: String, site: SearchSite, count: Int): List<SearchResult> = withContext(Dispatchers.IO) {
        val args = buildList {
            addAll(listOf("--flat-playlist", "-J", "--no-warnings", "--socket-timeout", "15"))
            jsRuntime.arg()?.let { addAll(listOf("--js-runtimes", it)) }
            addAll(listOf("--", "${site.prefix}$count:$words"))
        }
        searchResults(parseObject(ytDlp(args)))
    }

    /** What a player can open right now. [again] when the last answer no longer works. */
    suspend fun stream(url: String, audioOnly: Boolean, again: Boolean = false): OnlineStream {
        if (again) infos.discard(url)
        val known = synchronized(cache) { cache[url] }?.info
        fun args(session: SiteSession?) = YtDlpArgs.stream(
            url, audioOnly, session?.cookiesPath ?: known?.cookiesPath, session?.userAgent ?: known?.userAgent, jsRuntime.arg(),
            infos.fresh(url).takeIf { session == null && known?.cookiesPath == null && known?.userAgent == null }, known?.referer,
        )
        val root = try {
            parseObject(ytDlp(args(null)))
        } catch (e: IOException) {
            if (known?.cookiesPath != null || !ErrorClassifier.asksToSignIn(e)) throw e
            parseObject(ytDlp(args(sessions.open(url) ?: throw e)))
        }
        return withContext(Dispatchers.Default) { onlineStream(root) } ?: throw IOException("Requested format is not available")
    }

    private suspend fun ytDlp(args: List<String>): String =
        gate.useEngine { runner.run("extract-${processCount.incrementAndGet()}", args) {} }

    private fun parseObject(out: String): JsonObject {
        val start = out.indexOf('{')
        if (start < 0) throw IOException("yt-dlp returned no media information")
        return JsonParser.parseString(out.substring(start)).asJsonObject
    }

    private fun JsonObject.string(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private val processCount = AtomicInteger()
}
