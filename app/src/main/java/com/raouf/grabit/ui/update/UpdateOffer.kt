package com.raouf.grabit.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.raouf.grabit.R
import com.raouf.grabit.Words
import com.raouf.grabit.data.updater.AppUpdater
import com.raouf.grabit.data.updater.UpdateState
import com.raouf.grabit.data.updater.UpdateStep
import com.raouf.grabit.data.updater.plainNotes
import com.raouf.grabit.str
import com.raouf.grabit.ui.formatBytes
import kotlinx.coroutines.launch

/** The window that offers a new version; once accepted, a line that follows it. */
@Composable
fun UpdateOffer(updater: AppUpdater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val now = state ?: return
    if (now.asking) UpdateWindow(now, { scope.launch { updater.update() } }, { scope.launch { updater.later() } })
    else UpdateLine(now) { scope.launch { updater.update() } }
}

@Composable
private fun UpdateWindow(state: UpdateState, onUpdate: () -> Unit, onLater: () -> Unit) {
    val notes = plainNotes(state.update.changelog, french = Words.locale.language == "fr")
    AlertDialog(
        onDismissRequest = onLater,
        // A touch beside the window by mistake is no answer
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(str(R.string.grabit_x_is_here, state.update.versionName)) },
        text = {
            Column {
                if (notes.isNotEmpty()) {
                    Text(notes, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                }
                val size = state.update.bytes.takeIf { it > 0 }?.let(::formatBytes)
                Text(
                    when {
                        state.step == UpdateStep.READY -> str(R.string.already_downloaded_ready_to_install)
                        size != null -> str(R.string.x_to_download_your_files_and_settings_stay, size)
                        else -> str(R.string.your_files_and_settings_stay)
                    },
                    color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { Button(onUpdate) { Text(str(R.string.update)) } },
        dismissButton = { TextButton(onLater) { Text(str(R.string.later)) } },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
    )
}

@Composable
private fun UpdateLine(state: UpdateState, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        val version = state.update.versionName
        Text(
            when (state.step) {
                UpdateStep.OFFERED -> str(R.string.vx_available_tap_to_update, version)
                UpdateStep.WAITING_FOR_WIFI -> str(R.string.vx_waits_for_wifi, version)
                UpdateStep.DOWNLOADING -> str(R.string.downloading_vx, version)
                UpdateStep.READY -> str(R.string.vx_ready_tap_to_install, version)
                UpdateStep.FAILED -> str(R.string.vx_didnt_arrive_tap_to_retry, version)
            },
            Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
        if (state.step == UpdateStep.DOWNLOADING) LinearProgressIndicator(
            { state.progress }, Modifier.width(60.dp), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f),
        )
    }
}
