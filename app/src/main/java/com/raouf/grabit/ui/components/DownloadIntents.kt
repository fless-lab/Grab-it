package com.raouf.grabit.ui.components

import com.raouf.grabit.domain.model.FileKind
import android.webkit.MimeTypeMap
import com.raouf.grabit.str
import com.raouf.grabit.R
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.core.content.FileProvider
import com.raouf.grabit.domain.model.Download
import java.io.File

fun shareFile(context: Context, download: Download) {
    val uri = shareableUri(context, download) ?: return
    val intent = Intent(Intent.ACTION_SEND)
        .setType(mimeOf(download))
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.open(Intent.createChooser(intent, str(R.string.share)))
}

fun openWith(context: Context, download: Download) {
    context.open(Intent.createChooser(viewing(context, download) ?: return, str(R.string.open_with)))
}

/** In the app the phone uses for this kind of file. */
fun openFile(context: Context, download: Download) {
    context.open(viewing(context, download) ?: return)
}

private fun viewing(context: Context, download: Download): Intent? = shareableUri(context, download)?.let { uri ->
    Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(download)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

fun openFolder(context: Context, download: Download) {
    val file = download.filePath?.let(Uri::parse)
    val folder = if (file != null && DocumentsContract.isDocumentUri(context, file)) {
        // Document ids of on-device files look like "primary:Movies/clip.mp4".
        val parent = DocumentsContract.getDocumentId(file).substringBeforeLast('/')
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(
                DocumentsContract.buildDocumentUriUsingTree(file, parent), DocumentsContract.Document.MIME_TYPE_DIR,
            )
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } else {
        Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
    }
    context.open(folder)
}

fun copyText(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, str(R.string.x_copied, label), Toast.LENGTH_SHORT).show()
    }
}

private fun shareableUri(context: Context, download: Download): Uri? {
    val path = download.filePath ?: return null
    return if (path.startsWith("/")) FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
    else Uri.parse(path)
}

private fun mimeOf(download: Download) = when (download.kind) {
    FileKind.AUDIO -> "audio/*"
    FileKind.VIDEO -> "video/*"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(download.quality.lowercase()) ?: "application/octet-stream"
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, str(R.string.no_app_on_this_phone_can), Toast.LENGTH_SHORT).show()
    }
}
