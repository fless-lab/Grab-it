package com.raouf.grabit

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import com.raouf.grabit.ui.player.PlayerActivity

/**
 * "Open with Grab'it" from any file app. The only door other apps have to the player: it takes a file they are allowed
 * to share and nothing else, so that they can't steer the player towards this app's own files.
 */
class OpenMediaActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && uri?.scheme == "content" && uri.authority != "$packageName.files") {
            val type = intent.type ?: try { contentResolver.getType(uri) } catch (_: RuntimeException) { null }
            PlayerActivity.open(this, uri, nameOf(uri), type.orEmpty().startsWith("audio/"))
        }
        finish()
    }

    private fun nameOf(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: RuntimeException) {
        null
    }?.substringBeforeLast('.')?.ifBlank { null } ?: str(R.string.video)
}
