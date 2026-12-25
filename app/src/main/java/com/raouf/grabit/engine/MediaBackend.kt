package com.raouf.grabit.engine

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.engine.model.EngineSettings
import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.JsRuntimeProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** Video and audio sites, through yt-dlp. */
class MediaBackend @Inject constructor(
    private val runner: YtDlpRunner,
    private val gate: EngineGate,
    private val logs: DownloadLogStore,
    private val settings: EngineSettings,
    private val jsRuntime: JsRuntimeProvider,
    private val infos: MediaInfoStore,
    private val sessions: SiteSessions,
) : DownloadBackend {

    override suspend fun accepts(item: DownloadEntity): Boolean =
        item.url.startsWith("http://", ignoreCase = true) || item.url.startsWith("https://", ignoreCase = true)

    /** Downloads that turned out to need the account the user is signed in to. */
    private val signedIn = ConcurrentHashMap<Long, SiteSession>()

    private fun withSession(item: DownloadEntity): DownloadEntity =
        signedIn[item.id]?.let { item.copy(cookiesPath = it.cookiesPath, userAgent = it.userAgent) } ?: item

    override suspend fun prepare(item: DownloadEntity): Prepared {
        val known = withSession(item)
        return try {
            analyse(known)
        } catch (e: IOException) {
            if (known.cookiesPath != null || !ErrorClassifier.asksToSignIn(e)) throw e
            signedIn[item.id] = sessions.open(item.url) ?: throw e
            analyse(withSession(item))
        }
    }

    private suspend fun analyse(item: DownloadEntity): Prepared {
        val args = YtDlpArgs.infoJson(
            item.url, item.formatId, item.isAudioOnly, !settings.maxQuality(),
            item.cookiesPath, item.userAgent, jsRuntime.arg(), rememberedInfo(item), item.referer,
        )
        val out = forgettingInfoOnError(item) { gate.useEngine { runner.run("info-${item.id}", args) {} } }
        val start = out.indexOf('{')
        if (start < 0) throw IOException("yt-dlp returned no media information")
        val root = JsonParser.parseString(out.substring(start)).asJsonObject
        if (!item.hasIdentity()) withContext(Dispatchers.IO) { infos.save(item.url, root) }
        val info = root.array("entries")?.firstOrNull { it.isJsonObject }?.asJsonObject ?: root

        val chosen = info.array("requested_formats")?.map { it.asJsonObject } ?: listOf(info)
        val requested = soundFirst(chosen)
        val streams = LinkedHashMap<String, Long?>()
        requested.forEach { format -> format.string("format_id")?.let { streams[it] = format.streamBytes() } }
        return Prepared(
            title = info.string("title"),
            thumbnail = info.string("thumbnail"),
            totalBytes = if (streams.isNotEmpty() && streams.values.all { it != null }) streams.values.sumOf { it ?: 0L } else null,
            streams = streams,
            shares = sharesOf(requested),
            note = PartNote(
                info.number("duration")?.let { (it * 1000).toLong() },
                requested.map { PartNote.Part(it.string("format_id").orEmpty(), it.string("ext").orEmpty(), it.streamBytes()) },
            ).takeIf { note -> note.parts.none { it.format.isEmpty() || it.ext.isEmpty() } },
            format = requested.joinToString("+") { it.string("format_id").orEmpty() }.takeIf { requested !== chosen },
        )
    }

    /** From the bitrates; a site that gives none rarely has sound bigger than a tenth of the picture. */
    private fun sharesOf(formats: List<JsonObject>): Map<String, Double> {
        val rates = formats.map { it.number("tbr") ?: it.number(if (it.string("vcodec") == "none") "abr" else "vbr") }
        val known = rates.all { it != null && it > 0 }
        return formats.mapIndexed { index, format ->
            format.string("format_id").orEmpty() to if (known) rates[index]!! else if (format.string("vcodec") == "none") 0.1 else 0.9
        }.toMap()
    }

    /**
     * The sound is small: fetched first, the picture can be watched while it arrives. Only when both have names that
     * can be asked for.
     */
    private fun soundFirst(formats: List<JsonObject>): List<JsonObject> {
        fun JsonObject.lacks(codec: String) = string(codec) == "none"
        val sound = formats.singleOrNull { it.lacks("vcodec") } ?: return formats
        val picture = formats.singleOrNull { it.lacks("acodec") } ?: return formats
        val nameable = formats.size == 2 && formats.all { plainName.matches(it.string("format_id").orEmpty()) }
        return if (nameable) listOf(sound, picture) else formats
    }

    override suspend fun download(
        item: DownloadEntity,
        prepared: Prepared,
        workDir: File,
        emit: (BackendEvent) -> Unit,
    ): File {
        @Suppress("NAME_SHADOWING") val item = withSession(item)
        val args = YtDlpArgs.download(
            ArgsInput(
                url = item.url, workDir = workDir, id = item.id, formatId = item.formatId,
                isAudioOnly = item.isAudioOnly, subLangs = item.subLangs, cookiesPath = item.cookiesPath,
                userAgent = item.userAgent, compatSort = !settings.maxQuality(), jsRuntimeArg = jsRuntime.arg(),
                infoFile = rememberedInfo(item), referer = item.referer, chosen = prepared.format,
                speedLimit = settings.speedLimit(),
            ),
        )
        if (item.isAudioOnly) discardInterruptedConversion(workDir)
        val tracker = ProgressTracker(prepared.streams, item.downloadedBytes, prepared.shares)
        var finalPath: String? = null

        forgettingInfoOnError(item) { gate.useEngine {
            stoppingHelpers(workDir) { runner.run("download-${item.id}", args) { line ->
                when {
                    tracker.onLine(line) -> emit(
                        BackendEvent.Progress(
                            tracker.fraction, tracker.downloadedBytes, tracker.totalBytes, tracker.speed, timeLeft(tracker),
                        ),
                    )
                    PROGRESS_PREFIX in line -> Unit
                    FINAL_PATH_PREFIX in line -> finalPath = line.substringAfter(FINAL_PATH_PREFIX).trim()
                    else -> {
                        logs.append(item.id, line)
                        if (postProcessors.any { it in line }) emit(BackendEvent.PostProcessing)
                    }
                }
            } }
        } }
        return finalPath?.let(::File)?.takeIf { it.isFile }
            ?: throw IOException("yt-dlp finished without producing a file")
    }

    /** Links opened with an account keep their own analysis: what it finds depends on who is asking. */
    private fun DownloadEntity.hasIdentity() = cookiesPath != null || userAgent != null

    private fun rememberedInfo(item: DownloadEntity): File? = if (item.hasIdentity()) null else infos.fresh(item.url)

    /** The next attempt must not start again from what may have caused the failure. A pause keeps it. */
    private suspend fun <T> forgettingInfoOnError(item: DownloadEntity, block: suspend () -> T): T = try {
        block()
    } catch (e: IOException) {
        infos.discard(item.url)
        throw e
    }

    /** ffmpeg writes the MP3 under its final name: yt-dlp would take a half converted one for the finished file. */
    private suspend fun discardInterruptedConversion(workDir: File) = withContext(Dispatchers.IO) {
        workDir.listFiles().orEmpty().filter { it.extension == "mp3" }.forEach { it.delete() }
    }

    private suspend fun stoppingHelpers(workDir: File, block: suspend () -> Unit) {
        try {
            block()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runner.killHelpers(workDir) }
        }
    }

    /** yt-dlp only estimates the current stream; video and audio are separate streams. */
    private fun timeLeft(tracker: ProgressTracker): Long? {
        val total = tracker.totalBytes ?: return tracker.eta
        val speed = tracker.speed?.takeIf { it > 0 } ?: return null
        return (total - tracker.downloadedBytes).coerceAtLeast(0) / speed
    }

    override suspend fun repair() {
        gate.update()
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.array(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.number(key: String): Double? =
        try { get(key)?.takeIf { it.isJsonPrimitive }?.asDouble } catch (_: NumberFormatException) { null }

    private fun JsonObject.streamBytes(): Long? =
        listOf("filesize", "filesize_approx").firstNotNullOfOrNull { key -> number(key)?.toLong()?.takeIf { it > 0 } }

    private companion object {
        /** With a digit: words such as "best" or "mp4" mean something else to yt-dlp. */
        val plainName = Regex("""(?=.*\d)[\w.-]+""")
        val postProcessors = listOf("[Merger]", "[ExtractAudio]", "[EmbedSubtitle]")
    }
}
