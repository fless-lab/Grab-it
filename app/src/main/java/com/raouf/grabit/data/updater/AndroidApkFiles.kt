package com.raouf.grabit.data.updater

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.raouf.grabit.R
import com.raouf.grabit.str
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class AndroidApkFiles @Inject constructor(@ApplicationContext private val context: Context) : ApkFiles {
    private val manager = context.getSystemService(DownloadManager::class.java)

    override fun fetch(url: String, version: String, onlyWifi: Boolean): Long {
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.listFiles()
            ?.filter { it.name.startsWith("grabit-") && it.name.endsWith(".apk") }?.forEach { it.delete() }
        return manager.enqueue(
            DownloadManager.Request(Uri.parse(url))
                .setTitle("Grab'it $version")
                .setDescription(str(R.string.downloading_update))
                .setMimeType(APK)
                .setAllowedOverMetered(!onlyWifi)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "grabit-$version.apk")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE),
        )
    }

    override fun look(id: Long): ApkState? = manager.query(DownloadManager.Query().setFilterById(id))?.use { row ->
        if (!row.moveToFirst()) return null
        fun long(name: String) = row.getLong(row.getColumnIndexOrThrow(name))
        val total = long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        val done = long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val step = when (long(DownloadManager.COLUMN_STATUS).toInt()) {
            // The file may have been deleted by hand
            DownloadManager.STATUS_SUCCESSFUL -> if (manager.getUriForDownloadedFile(id) != null && isThere(id)) UpdateStep.READY else UpdateStep.FAILED
            DownloadManager.STATUS_FAILED -> UpdateStep.FAILED
            DownloadManager.STATUS_PAUSED ->
                if (long(DownloadManager.COLUMN_REASON).toInt() == DownloadManager.PAUSED_QUEUED_FOR_WIFI) UpdateStep.WAITING_FOR_WIFI else UpdateStep.DOWNLOADING
            else -> UpdateStep.DOWNLOADING
        }
        ApkState(step, if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f)
    }

    private fun isThere(id: Long) = try {
        manager.openDownloadedFile(id).use { it.statSize > 0 }
    } catch (_: Exception) {
        false
    }

    override fun remove(id: Long) {
        manager.remove(id)
    }

    override fun install(id: Long) {
        val file = manager.getUriForDownloadedFile(id) ?: return
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(file, APK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    private companion object {
        const val APK = "application/vnd.android.package-archive"
    }
}
