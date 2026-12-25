package com.raouf.grabit.ui.components

import com.raouf.grabit.ui.qualityName
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.ui.formatBytes
import com.raouf.grabit.ui.theme.SpaceMonoFont

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadDetailsSheet(download: Download, loadLog: suspend (Long) -> String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val log by produceState("", download.id, download.status) { value = loadLog(download.id) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        ) {
            Text(
                download.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (download.status == DownloadStatus.FAILED) {
                Spacer(Modifier.height(8.dp))
                Text(
                    errorMessage(download.errorKind),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(16.dp))
            Detail(str(R.string.site), download.siteName)
            Detail(str(R.string.quality), qualityName(download.quality))
            (download.fileSize ?: download.totalBytes)?.let { Detail(str(R.string.size), formatBytes(it)) }
            Detail(str(R.string.link), download.url)

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str(R.string.log),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (log.isNotBlank()) {
                    TextButton(onClick = { copyText(context, str(R.string.log), "${download.url}\n\n$log") }) { Text(str(R.string.copy)) }
                }
            }
            Text(
                log.ifBlank { str(R.string.nothing_logged_for_this_download) },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = SpaceMonoFont, fontWeight = FontWeight.Normal),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = log.isBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
