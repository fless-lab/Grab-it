package com.raouf.grabit.engine

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadLogStore @Inject constructor(@ApplicationContext ctx: Context) {

    private val dir = File(ctx.filesDir, "logs")
    private val buffers = mutableMapOf<Long, ArrayDeque<String>>()

    @Synchronized
    fun append(id: Long, line: String) {
        val buffer = bufferOf(id)
        buffer.addLast(line)
        while (buffer.size > MAX_LINES) buffer.removeFirst()
    }

    suspend fun flush(id: Long) = withContext(Dispatchers.IO) { writeToDisk(id) }

    @Synchronized
    fun read(id: Long): String = bufferOf(id).joinToString("\n")

    @Synchronized
    fun delete(id: Long) {
        buffers.remove(id)
        fileOf(id).delete()
    }

    fun ids(): List<Long> = dir.listFiles().orEmpty().mapNotNull { it.nameWithoutExtension.toLongOrNull() }

    @Synchronized
    private fun writeToDisk(id: Long) {
        val buffer = buffers[id] ?: return
        try {
            dir.mkdirs()
            fileOf(id).writeText(buffer.joinToString("\n"))
        } catch (_: IOException) {
            // A full disk: the log stays in memory, and must not take the download down with it.
        }
    }

    private fun bufferOf(id: Long): ArrayDeque<String> = buffers.getOrPut(id) {
        val file = fileOf(id)
        if (file.exists()) ArrayDeque(file.readLines().takeLast(MAX_LINES)) else ArrayDeque()
    }

    private fun fileOf(id: Long) = File(dir, "$id.log")

    private companion object {
        const val MAX_LINES = 200
    }
}
