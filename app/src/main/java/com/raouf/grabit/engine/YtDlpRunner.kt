package com.raouf.grabit.engine

import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import javax.inject.Inject

interface YtDlpRunner {
    /** Returns full stdout. Throws [IOException] carrying stderr when yt-dlp fails or is killed. */
    suspend fun run(processId: String, args: List<String>, onLine: (String) -> Unit): String

    fun kill(processId: String): Boolean
}

class YoutubeDlRunner @Inject constructor() : YtDlpRunner {

    override suspend fun run(processId: String, args: List<String>, onLine: (String) -> Unit): String =
        runInterruptible(Dispatchers.IO) {
            val request = YoutubeDLRequest(emptyList<String>()).addCommands(args)
            try {
                YoutubeDL.getInstance().execute(request, processId) { _, _, line -> onLine(line) }.out
            } catch (e: YoutubeDLException) {
                throw IOException(e.message, e)
            } catch (e: YoutubeDL.CanceledException) {
                throw IOException("yt-dlp process was killed", e)
            }
        }

    override fun kill(processId: String): Boolean = YoutubeDL.getInstance().destroyProcessById(processId)
}
