package com.raouf.grabit.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.raouf.grabit.watch.PlayingFrom
import com.raouf.grabit.watch.WatchView

/** Before the first picture. [watch] is null for a video that isn't being downloaded. */
@Composable
internal fun Starting(watch: WatchView?, onRetry: () -> Unit, onBack: () -> Unit) = Column(
    Modifier.padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
) {
    val stuck = watch != null && watch.siteFailed && watch.stopped
    if (stuck) Icon(Icons.Rounded.CloudOff, null, Modifier.size(48.dp), tint = Color.White.copy(alpha = 0.6f))
    else CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
    Text(
        when {
            watch == null -> "Asking the site for the video"
            stuck -> "The download is stopped and the site can't be reached."
            watch.siteFailed -> "The video starts by itself as soon as enough has arrived. ${watch.percent}% is here."
            else -> "Getting the beginning of the video"
        },
        color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
    )
    if (stuck) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onRetry) { Text("Try again") }
        TextButton(onBack) { Text("Go back") }
    }
}

/** Where the picture comes from, above the seek bar. */
@Composable
internal fun WatchLine(watch: WatchView, onResume: () -> Unit, modifier: Modifier) = Row(
    modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Text(
        when {
            watch.from == PlayingFrom.SITE -> "Playing from the site, ${watch.percent}% downloaded"
            watch.stopped -> "Download stopped at ${watch.percent}%"
            else -> "Downloading, ${watch.percent}%"
        },
        color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge,
    )
    if (watch.stopped) TextButton(onResume) { Text("Resume") }
}

internal fun caughtUp(watch: WatchView?): String =
    if (watch?.stopped == true) "The download is stopped" else "Waiting for the download"
