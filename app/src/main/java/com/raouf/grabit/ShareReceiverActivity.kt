package com.raouf.grabit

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Regex("https?://\\S+").find(it)?.value }
        if (url == null || savedInstanceState != null) {
            if (url == null) Toast.makeText(this, str(R.string.no_link_found_in_what_you), Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // Stays open until the download is scheduled: Android refuses to start one from the background.
        lifecycleScope.launch {
            if (prefs.quickMode.first() && !isPlaylistUrl(url)) {
                repository.enqueueLink(url)
                Toast.makeText(this@ShareReceiverActivity, str(R.string.added_to_grabit), Toast.LENGTH_SHORT).show()
            } else {
                startActivity(
                    Intent(this@ShareReceiverActivity, MainActivity::class.java)
                        .setAction(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, url)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            finish()
        }
    }
}
