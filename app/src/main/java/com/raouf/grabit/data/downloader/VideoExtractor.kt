package com.raouf.grabit.data.downloader

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.async
import com.raouf.grabit.engine.direct.FoundFile
import com.raouf.grabit.engine.direct.DirectBackend
import com.raouf.grabit.domain.model.VideoFormat
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.raouf.grabit.watch.OnlineStream
import com.raouf.grabit.domain.model.PlaylistEntry
import com.raouf.grabit.domain.model.PlaylistInfo
import com.raouf.grabit.domain.model.SearchResult
import com.raouf.grabit.domain.model.SearchSite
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
    private val direct: DirectBackend,
) {

    companion object {
        private const val CACHE_TTL_MS = 60 * 60 * 1000L // 1 hour
        private const val CACHE_MAX_SIZE = 20
        private const val LIST_LIMIT = 500
        private const val FILE_ANSWER_MS = 10_000L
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

    /** Asks the server for a file while the page is being read: whichever it is, no time is lost. */
    suspend fun extract(url: String, forceRefresh: Boolean = false, referer: String? = null): VideoInfo = supervisorScope {
        if (VideoSource.fromUrl(url) != VideoSource.OTHER) return@supervisorScope extractPage(url, forceRefresh, referer)
        val page = async { extractPage(url, forceRefresh, referer) }
        val file = try {
            withTimeoutOrNull(FILE_ANSWER_MS) { direct.find(url, referer) }
        } catch (_: IOException) {
            null // The page's own error says more
        }
        if (file == null) return@supervisorScope page.await()
        page.cancel()
        fileInfo(url, file, referer)
    }

    private fun fileInfo(url: String, found: FoundFile, referer: String?): VideoInfo {
        val file = found.remote
        val asIs = VideoFormat(Formats.FILE, file.extension, file.extension.uppercase(), file.bytes, file.isAudio)
        val sound = VideoFormat(Formats.AUDIO, "mp3", Formats.MP3, null, true)
        return VideoInfo(
            url = url, title = file.title, thumbnail = null, duration = null, uploader = null, source = VideoSource.OTHER,
            formats = if (file.isVideo || (file.isAudio && file.extension != "mp3")) listOf(asIs, sound) else listOf(asIs),
            cookiesPath = found.session?.cookiesPath, userAgent = found.session?.userAgent, referer = referer,
        )
    }

    private suspend fun extractPage(url: String, forceRefresh: Boolean, referer: String?): VideoInfo = withContext(Dispatchers.IO) {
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

        val formats = qualitiesOf(json, duration, !settings.maxQuality())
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
