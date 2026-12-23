package com.raouf.grabit.engine

import android.content.Context
import com.google.gson.JsonObject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What yt-dlp already found out about a link, so that starting a download doesn't analyse the page again. Stream
 * addresses expire: yt-dlp goes back to the page by itself when a remembered one no longer works.
 */
@Singleton
class MediaInfoStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val dir get() = File(context.cacheDir, "mediainfo")

    fun fresh(url: String): File? = file(url).takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() in 0 until TTL_MS }

    /** Only single videos: a remembered list would be downloaded whole. Failing to remember is harmless. */
    fun save(url: String, info: JsonObject) {
        if (info.has("entries")) return discard(url)
        val target = file(url)
        val temp = File(dir, "${target.name}.${System.nanoTime()}.tmp")
        try {
            dir.mkdirs()
            dir.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() >= TTL_MS }.forEach { it.delete() }
            temp.writeText(info.toString())
            if (!temp.renameTo(target)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }

    fun discard(url: String) {
        file(url).delete()
    }

    private fun file(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.json")
    }

    private companion object {
        const val TTL_MS = 60 * 60 * 1000L
    }
}
