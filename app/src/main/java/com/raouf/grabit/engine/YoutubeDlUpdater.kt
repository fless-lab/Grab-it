package com.raouf.grabit.engine

import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDL.UpdateChannel
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

class YoutubeDlUpdater @Inject constructor(@ApplicationContext private val ctx: Context) : EngineUpdater {

    override suspend fun init() = withContext(Dispatchers.IO) {
        try {
            YoutubeDL.getInstance().init(ctx)
            FFmpeg.getInstance().init(ctx)
        } catch (e: YoutubeDLException) {
            Log.e(TAG, "yt-dlp initialization failed", e)
            throw IOException(e)
        } catch (e: LinkageError) {
            Log.e(TAG, "yt-dlp native libraries are missing", e)
            throw IOException(e)
        }
    }

    override suspend fun update(channel: String): UpdateOutcome = withContext(Dispatchers.IO) {
        val target = if (channel == "nightly") UpdateChannel._NIGHTLY else UpdateChannel._STABLE
        try {
            when (YoutubeDL.getInstance().updateYoutubeDL(ctx, target)) {
                YoutubeDL.UpdateStatus.DONE -> UpdateOutcome.UPDATED
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> UpdateOutcome.ALREADY_UP_TO_DATE
                null -> UpdateOutcome.FAILED
            }
        } catch (e: YoutubeDLException) {
            Log.w(TAG, "yt-dlp update failed", e)
            UpdateOutcome.FAILED
        }
    }

    override fun version(): String? = YoutubeDL.getInstance().versionName(ctx)

    private companion object {
        const val TAG = "YoutubeDlUpdater"
    }
}
