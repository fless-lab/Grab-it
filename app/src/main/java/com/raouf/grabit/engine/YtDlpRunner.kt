package com.raouf.grabit.engine

import android.content.Context
import android.os.Process
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.io.IOException
import javax.inject.Inject

interface YtDlpRunner {
    /** Returns full stdout. Throws [IOException] carrying stderr when yt-dlp fails or is killed. */
    suspend fun run(processId: String, args: List<String>, onLine: (String) -> Unit): String

    fun kill(processId: String): Boolean

    /** Ends helper programs still working in [dir]: stopping yt-dlp does not stop the ffmpeg it started. */
    fun killHelpers(dir: File)
}

class YoutubeDlRunner @Inject constructor(@ApplicationContext context: Context) : YtDlpRunner {

    private val cache = EngineCache(File(context.cacheDir, "yt-dlp"), File(context.noBackupFilesDir, "yt-dlp-plugins"))

    override suspend fun run(processId: String, args: List<String>, onLine: (String) -> Unit): String =
        runInterruptible(Dispatchers.IO) {
            val request = YoutubeDLRequest(emptyList<String>()).addCommands(args)
            // As options: the library adds --no-cache-dir unless it finds one here
            cache.prepare().forEach { (name, value) -> request.addOption(name, value) }
            try {
                YoutubeDL.getInstance().execute(request, processId) { _, _, line -> onLine(line) }.out
            } catch (e: YoutubeDLException) {
                throw IOException(e.message, e)
            } catch (e: YoutubeDL.CanceledException) {
                throw IOException("yt-dlp process was killed", e)
            }
        }

    override fun killHelpers(dir: File) {
        val needle = "${dir.path}/"
        File("/proc").listFiles().orEmpty().forEach { entry ->
            val pid = entry.name.toIntOrNull() ?: return@forEach
            val command = try { File(entry, "cmdline").readText() } catch (_: IOException) { return@forEach }
            if (needle in command) Process.killProcess(pid)
        }
    }

    override fun kill(processId: String): Boolean = YoutubeDL.getInstance().destroyProcessById(processId)
}
