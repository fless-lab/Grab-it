package com.raouf.grabit.ui.components

import com.raouf.grabit.engine.Formats
import androidx.annotation.StringRes
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.engine.model.LiveProgress
import com.raouf.grabit.engine.model.WaitReason
import com.raouf.grabit.ui.lists.AddToListSheet
import com.raouf.grabit.ui.theme.warning
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd

/** A download with its live progress, menu, delete confirmation and details. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadListItem(
    download: Download,
    actions: DownloadActions,
    onPlay: (Download) -> Unit,
    onWatch: (Download) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val live by remember(download.id) { actions.progressOf(download.id) }.collectAsStateWithLifecycle(null)
    var confirmDelete by rememberSaveable(download.id) { mutableStateOf(false) }
    var showDetails by rememberSaveable(download.id) { mutableStateOf(false) }
    var addToList by rememberSaveable(download.id) { mutableStateOf(false) }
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
                when {
                    !completed || download.fileMissing || download.filePath == null -> showDetails = true
                    download.kind.isMedia -> onPlay(download)
                    else -> openFile(context, download)
                }
            },
            onWatch = { onWatch(download) },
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
                    Item(Icons.AutoMirrored.Rounded.OpenInNew, str(R.string.open_with)) { openWith(context, download) }
                    Item(Icons.Rounded.FolderOpen, str(R.string.open_folder)) { openFolder(context, download) }
                }
                if (!download.isHidden && download.kind.isMedia) Item(Icons.AutoMirrored.Rounded.PlaylistAdd, str(R.string.add_to_a_list)) { addToList = true }
                if (download.isHidden) {
                    Item(Icons.Rounded.LockOpen, str(R.string.take_out_of_safe_zone)) { actions.unhide(download.id) }
                } else if (completed) {
                    Item(Icons.Rounded.Lock, str(R.string.move_to_safe_zone)) { actions.hide(download.id) }
                }
                if (!completed && download.kind.isMedia) Item(Icons.Rounded.PlayArrow, if (download.isAudioOnly) str(R.string.listen_now) else str(R.string.watch_now)) { onWatch(download) }
                if (completed) Item(Icons.Rounded.Download, str(R.string.download_again)) { actions.redownload(download) }
                Item(Icons.Rounded.ContentCopy, str(R.string.copy_link)) { copyText(context, str(R.string.link), download.url) }
                Item(Icons.Rounded.Info, str(R.string.details)) { showDetails = true }
                Item(Icons.Rounded.Delete, str(R.string.delete), MaterialTheme.colorScheme.error) { confirmDelete = true }
            },
        )
    }

    if (confirmDelete) {
        DeleteDialog(
            title = if (completed) str(R.string.delete_download) else str(R.string.cancel_this_download),
            name = download.title,
            hasFiles = completed && !download.fileMissing,
            onConfirm = { withFile -> confirmDelete = false; actions.delete(download.id, withFile) },
            onDismiss = { confirmDelete = false },
        )
    }
    if (addToList) AddToListSheet(download, onDismiss = { addToList = false })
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
        Icon(Icons.Rounded.Delete, str(R.string.delete), tint = MaterialTheme.colorScheme.error)
    }
}

private enum class MainAction(val icon: ImageVector, @StringRes val label: Int) {
    PAUSE(Icons.Rounded.Pause, R.string.pause),
    RESUME(Icons.Rounded.PlayArrow, R.string.resume),
    RETRY(Icons.Rounded.Refresh, R.string.retry),
    REDOWNLOAD(Icons.Rounded.Download, R.string.download_again),
    SHARE(Icons.Rounded.Share, R.string.share),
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
    onWatch: () -> Unit,
    onMainAction: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val status = statusLine(download, live, System.currentTimeMillis())
    val action = mainActionOf(download)
    val finished = download.status == DownloadStatus.COMPLETED

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (finished) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = { menuOpen = true })
            .padding(start = if (finished) 0.dp else 12.dp, top = if (finished) 6.dp else 12.dp, bottom = if (finished) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GrabThumbnail(
            download.picture, download.kind, arrived = if (finished) null else (status.fraction ?: download.progress),
            onPlay = onWatch.takeIf { !finished && download.kind.isMedia },
        )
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
                listOf(download.siteName, download.quality).filter { it.isNotBlank() && it != Formats.BEST }.joinToString(", "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (status.fraction == UNKNOWN_FRACTION) {
                Spacer(Modifier.height(8.dp))
                BusyBar()
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    status.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorOf(status.tone),
                    maxLines = if (status.tone == StatusTone.ERROR) 5 else if (status.trailing != null) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    // The speed is always whole; the time left takes what remains
                    modifier = if (status.trailing == null) Modifier.weight(1f) else Modifier,
                )
                status.trailing?.let {
                    Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                }
            }
        }
        IconButton(onClick = onMainAction) {
            Icon(action.icon, str(action.label), tint = MaterialTheme.colorScheme.onSurface)
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.width(36.dp)) {
                Icon(Icons.Rounded.MoreVert, str(R.string.more), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) { menu { menuOpen = false } }
        }
    }
}

/** Only while the size is still unknown: the picture says the rest. */
@Composable
private fun BusyBar() = LinearProgressIndicator(
    Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.outlineVariant,
)

@Composable
private fun colorOf(tone: StatusTone): Color = when (tone) {
    StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    StatusTone.ACTIVE -> MaterialTheme.colorScheme.primary
    StatusTone.WARNING -> MaterialTheme.colorScheme.warning
    StatusTone.ERROR -> MaterialTheme.colorScheme.error
}
