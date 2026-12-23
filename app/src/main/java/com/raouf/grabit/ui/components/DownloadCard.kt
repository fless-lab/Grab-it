package com.raouf.grabit.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.engine.model.WaitReason
import com.raouf.grabit.ui.theme.StatusWarning

/** A download with its live progress, menu, delete confirmation and details. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadListItem(
    download: Download,
    actions: DownloadActions,
    onPlay: (Download) -> Unit,
    onWatchOnline: (Download) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val live by remember(download.id) { actions.progressOf(download.id) }.collectAsStateWithLifecycle(null)
    var confirmDelete by rememberSaveable(download.id) { mutableStateOf(false) }
    var showDetails by rememberSaveable(download.id) { mutableStateOf(false) }
    val completed = download.status == DownloadStatus.COMPLETED

    // Swiping only asks: deleting always goes through the dialog.
    val swipe = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) confirmDelete = true
            false
        },
    )
    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = false,
        backgroundContent = { DeleteBackground() },
        modifier = modifier,
    ) {
        DownloadCard(
            download = download,
            live = live,
            onClick = {
                if (completed && !download.fileMissing && download.filePath != null) onPlay(download) else showDetails = true
            },
            onMainAction = {
                when (mainActionOf(download)) {
                    MainAction.PAUSE -> actions.pause(download.id)
                    MainAction.RESUME -> actions.resume(download.id)
                    MainAction.RETRY -> actions.retry(download.id)
                    MainAction.REDOWNLOAD -> actions.redownload(download)
                    MainAction.SHARE -> shareFile(context, download)
                }
            },
            menu = { close ->
                @Composable
                fun Item(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.onSurface, run: () -> Unit) =
                    DropdownMenuItem(
                        text = { Text(label, color = tint) },
                        leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) },
                        onClick = { close(); run() },
                    )
                if (completed && !download.fileMissing) {
                    Item(Icons.AutoMirrored.Rounded.OpenInNew, "Open with") { openWith(context, download) }
                    Item(Icons.Rounded.FolderOpen, "Open folder") { openFolder(context, download) }
                }
                if (download.isHidden) {
                    Item(Icons.Rounded.LockOpen, "Take out of Safe Zone") { actions.unhide(download.id) }
                } else if (completed) {
                    Item(Icons.Rounded.Lock, "Move to Safe Zone") { actions.hide(download.id) }
                }
                if (!completed && !download.isAudioOnly) {
                    Item(Icons.Rounded.PlayArrow, "Watch online now") { onWatchOnline(download) }
                }
                if (completed) Item(Icons.Rounded.Download, "Download again") { actions.redownload(download) }
                Item(Icons.Rounded.ContentCopy, "Copy link") { copyText(context, "Link", download.url) }
                Item(Icons.Rounded.Info, "Details") { showDetails = true }
                Item(Icons.Rounded.Delete, "Delete", MaterialTheme.colorScheme.error) { confirmDelete = true }
            },
        )
    }

    if (confirmDelete) {
        DeleteDialog(
            title = if (completed) "Delete download?" else "Cancel this download?",
            name = download.title,
            hasFiles = completed && !download.fileMissing,
            onConfirm = { withFile -> confirmDelete = false; actions.delete(download.id, withFile) },
            onDismiss = { confirmDelete = false },
        )
    }
    if (showDetails) DownloadDetailsSheet(download, actions::log) { showDetails = false }
}

@Composable
fun DeleteBackground() {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
            .padding(end = 24.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Icon(Icons.Rounded.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
    }
}

private enum class MainAction(val icon: ImageVector, val label: String) {
    PAUSE(Icons.Rounded.Pause, "Pause"),
    RESUME(Icons.Rounded.PlayArrow, "Resume"),
    RETRY(Icons.Rounded.Refresh, "Retry"),
    REDOWNLOAD(Icons.Rounded.Download, "Download again"),
    SHARE(Icons.Rounded.Share, "Share"),
}

private fun mainActionOf(download: Download): MainAction = when (download.status) {
    DownloadStatus.PAUSED -> MainAction.RESUME
    DownloadStatus.FAILED -> MainAction.RETRY
    DownloadStatus.WAITING -> if (download.waitReason == WaitReason.STORAGE.name) MainAction.RETRY else MainAction.PAUSE
    DownloadStatus.COMPLETED -> if (download.fileMissing) MainAction.REDOWNLOAD else MainAction.SHARE
    else -> MainAction.PAUSE
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadCard(
    download: Download,
    live: LiveProgress?,
    onClick: () -> Unit,
    onMainAction: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val status = statusLine(download, live, System.currentTimeMillis())
    val action = mainActionOf(download)

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = { menuOpen = true })
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(download)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                download.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                listOf(download.source.displayName, download.quality).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            status.fraction?.let { fraction ->
                Spacer(Modifier.height(8.dp))
                ProgressBar(fraction, status.tone)
            }
            Spacer(Modifier.height(4.dp))
            Row {
                Text(
                    status.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorOf(status.tone),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                status.trailing?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        IconButton(onClick = onMainAction) {
            Icon(action.icon, action.label, tint = MaterialTheme.colorScheme.onSurface)
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.width(36.dp)) {
                Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) { menu { menuOpen = false } }
        }
    }
}

@Composable
private fun Thumbnail(download: Download) {
    Box(
        Modifier
            .size(width = 88.dp, height = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (download.isAudioOnly) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile,
            null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (download.thumbnail != null) {
            AsyncImage(download.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, tone: StatusTone) {
    val modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
    val color = if (tone == StatusTone.ACTIVE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.outline
    if (fraction == UNKNOWN_FRACTION) {
        LinearProgressIndicator(modifier, color, track)
    } else {
        val animated by animateFloatAsState(fraction, label = "progress")
        LinearProgressIndicator({ animated }, modifier, color, track, gapSize = 0.dp, drawStopIndicator = {})
    }
}

@Composable
private fun colorOf(tone: StatusTone): Color = when (tone) {
    StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    StatusTone.ACTIVE -> MaterialTheme.colorScheme.primary
    StatusTone.WARNING -> StatusWarning
    StatusTone.ERROR -> MaterialTheme.colorScheme.error
}
