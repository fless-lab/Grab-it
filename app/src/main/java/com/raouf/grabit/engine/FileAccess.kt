package com.raouf.grabit.engine

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import javax.inject.Inject

/** Handles both content:// locations and absolute paths. */
interface FileAccess {
    fun size(location: String): Long?
    fun exists(location: String): Boolean = size(location) != null
    fun delete(location: String): Boolean
}

/** [expected] is unknown for entries made by old versions. */
fun isSameFile(actual: Long?, expected: Long?): Boolean =
    actual != null && (expected == null || expected <= 0 || actual == expected)

class AndroidFileAccess @Inject constructor(@ApplicationContext private val ctx: Context) : FileAccess {

    override fun size(location: String): Long? {
        if (!location.startsWith("content://")) return File(location).takeIf { it.exists() }?.length()
        return try {
            ctx.contentResolver.openFileDescriptor(Uri.parse(location), "r")?.use { it.statSize }
        } catch (_: FileNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun delete(location: String): Boolean {
        if (!location.startsWith("content://")) return File(location).delete()
        val uri = Uri.parse(location)
        return try {
            if (android.provider.DocumentsContract.isDocumentUri(ctx, uri)) {
                android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri)
            } else {
                ctx.contentResolver.delete(uri, null, null) > 0
            }
        } catch (_: FileNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
