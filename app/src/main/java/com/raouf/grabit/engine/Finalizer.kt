package com.raouf.grabit.engine

import com.raouf.grabit.engine.direct.RemoteFile
import android.webkit.MimeTypeMap
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.model.ErrorKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

data class SaveOptions(val treeUri: String?, val autoSubfolder: Boolean, val hideFromGallery: Boolean)

fun interface SaveOptionsProvider { suspend fun get(): SaveOptions }

class PrefsSaveOptions @Inject constructor(private val prefs: UserPreferences) : SaveOptionsProvider {
    override suspend fun get() =
        SaveOptions(prefs.downloadDirUri.first(), prefs.autoSubfolder.first(), prefs.hideFromGallery.first())
}

/** Copies a finished work file to the user's folder. The work file itself is left untouched. */
class Finalizer @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val options: SaveOptionsProvider,
    private val files: FileAccess,
) : FileFinalizer {

    private val resolver get() = ctx.contentResolver

    override suspend fun finalize(
        id: Long,
        workFile: File,
        title: String,
        source: VideoSource,
        isAudioOnly: Boolean,
        onProgress: (Float) -> Unit,
    ): FinalizeResult = withContext(Dispatchers.IO) {
        val journal = File(workFile.parentFile, JOURNAL)
        var destination: String? = null
        try {
            discardInterruptedCopy(journal)
            val saveOptions = options.get()
            val location = create(FileNaming.sanitize(title), workFile.extension, source, isAudioOnly, saveOptions)
            destination = location
            journal.writeText(location)

            copy(workFile, location, onProgress)
            val written = files.size(location)
            if (written != workFile.length()) {
                throw IOException("Copy is incomplete: $written of ${workFile.length()} bytes")
            }
            publish(location)
            FinalizeResult.Ok(location, written)
        } catch (e: CancellationException) {
            destination?.let(files::delete)
            throw e
        } catch (e: IOException) {
            failed(destination, e)
        } catch (e: SecurityException) {
            failed(destination, e)
        } catch (e: IllegalArgumentException) {
            failed(destination, e)
        } catch (e: IllegalStateException) {
            failed(destination, e)
        }
    }

    private fun failed(destination: String?, e: Exception): FinalizeResult {
        destination?.let(files::delete)
        return FinalizeResult.Failed(ErrorKind.STORAGE, e.message ?: e.toString())
    }

    private fun discardInterruptedCopy(journal: File) {
        if (!journal.isFile) return
        files.delete(journal.readText())
        journal.delete()
    }

    private fun create(name: String, ext: String, source: VideoSource, audio: Boolean, o: SaveOptions): String = when {
        o.treeUri != null -> createInTree(Uri.parse(o.treeUri), name, ext, source, audio, o)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> createInMediaStore(name, ext, source, audio, o)
        else -> createInPublicFolder(name, ext, source, audio, o)
    }

    private fun createInTree(
        tree: Uri, name: String, ext: String, source: VideoSource, audio: Boolean, o: SaveOptions,
    ): String {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val rootName = resolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: throw IOException("The download folder is no longer accessible")

        var dir = root
        FileNaming.subfolderPath(rootName, source, audio, o.autoSubfolder, RemoteFile.isMedia(ext)).forEach { segment ->
            dir = childrenNamed(dir, segment).firstOrNull { it.second == Document.MIME_TYPE_DIR }?.first
                ?: DocumentsContract.createDocument(resolver, dir, Document.MIME_TYPE_DIR, segment)
                ?: throw IOException("Cannot create folder $segment")
        }
        if (o.hideFromGallery && childrenNamed(dir, NOMEDIA).isEmpty()) {
            DocumentsContract.createDocument(resolver, dir, OCTET_STREAM, NOMEDIA)
        }
        return DocumentsContract.createDocument(resolver, dir, mimeOf(ext), "$name.$ext")?.toString()
            ?: throw IOException("Cannot create a file in the download folder")
    }

    /** One query for the whole folder; DocumentFile.findFile runs one per child. */
    private fun childrenNamed(dir: Uri, name: String): List<Pair<Uri, String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(dir, DocumentsContract.getDocumentId(dir))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        return resolver.query(children, columns, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    if (c.getString(1).equals(name, ignoreCase = true)) {
                        add(DocumentsContract.buildDocumentUriUsingTree(dir, c.getString(0)) to c.getString(2))
                    }
                }
            }
        } ?: emptyList()
    }

    private fun createInMediaStore(
        name: String, ext: String, source: VideoSource, audio: Boolean, o: SaveOptions,
    ): String {
        val folders = FileNaming.subfolderPath(null, source, audio, o.autoSubfolder, RemoteFile.isMedia(ext))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(ext))
            put(MediaStore.MediaColumns.RELATIVE_PATH, (listOf(Environment.DIRECTORY_DOWNLOADS) + folders).joinToString("/"))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return resolver.insert(collection, values)?.toString() ?: throw IOException("Cannot create a file in Downloads")
    }

    @Suppress("DEPRECATION")
    private fun createInPublicFolder(
        name: String, ext: String, source: VideoSource, audio: Boolean, o: SaveOptions,
    ): String {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = FileNaming.subfolderPath(null, source, audio, o.autoSubfolder, RemoteFile.isMedia(ext)).fold(downloads, ::File)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create folder $dir")
        if (o.hideFromGallery) File(dir, NOMEDIA).createNewFile()
        while (true) {
            val file = File(dir, FileNaming.uniqueName(name, ext) { File(dir, it).exists() })
            if (file.createNewFile()) return file.path
        }
    }

    private suspend fun copy(from: File, to: String, onProgress: (Float) -> Unit) {
        val total = from.length().coerceAtLeast(1)
        openForWrite(to).use { target ->
            FileInputStream(from).use { input ->
                FileOutputStream(target.fileDescriptor).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                    output.fd.sync()
                }
            }
        }
    }

    private fun openForWrite(location: String): ParcelFileDescriptor =
        if (location.startsWith("content://")) {
            resolver.openFileDescriptor(Uri.parse(location), "w") ?: throw IOException("Cannot write to $location")
        } else {
            ParcelFileDescriptor.open(File(location), ParcelFileDescriptor.MODE_WRITE_ONLY)
        }

    private fun publish(location: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val uri = Uri.parse(location)
        if (uri.authority != MediaStore.AUTHORITY) return
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    private fun mimeOf(ext: String): String = when (ext.lowercase()) {
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) ?: OCTET_STREAM
    }

    private companion object {
        const val JOURNAL = ".dest"
        const val NOMEDIA = ".nomedia"
        const val OCTET_STREAM = "application/octet-stream"
        const val BUFFER_BYTES = 1024 * 1024
    }
}
