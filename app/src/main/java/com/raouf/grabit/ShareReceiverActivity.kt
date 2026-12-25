package com.raouf.grabit

import com.raouf.grabit.engine.torrent.isTorrentLink
import com.raouf.grabit.domain.model.linkIn
import androidx.core.content.IntentCompat
import android.net.Uri
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.domain.model.isPlaylistUrl
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    @Inject lateinit var prefs: UserPreferences
    @Inject lateinit var repository: DownloadRepository

    /** A .torrent file sent by another app. */
    private fun file(intent: Intent): String? =
        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == "content" }?.toString()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = file(intent) ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::linkIn)
        if (url == null || savedInstanceState != null) {
            if (url == null) Toast.makeText(this, str(R.string.no_link_found_in_what_you), Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // Stays open until the download is scheduled: Android refuses to start one from the background.
        lifecycleScope.launch {
            if (prefs.quickMode.first() && !isPlaylistUrl(url) && !isTorrentLink(url)) {
                repository.enqueueLink(url)
                Toast.makeText(this@ShareReceiverActivity, str(R.string.added_to_grabit), Toast.LENGTH_SHORT).show()
            } else {
                startActivity(
                    Intent(this@ShareReceiverActivity, MainActivity::class.java)
                        .setAction(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, url)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .apply { if (url.startsWith("content://")) clipData = ClipData.newRawUri(null, Uri.parse(url)) },
                )
            }
            finish()
        }
    }
}
