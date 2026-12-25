package com.raouf.grabit.ui.torrent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.raouf.grabit.R
import com.raouf.grabit.domain.model.FileKind
import com.raouf.grabit.engine.torrent.TorrentFile
import com.raouf.grabit.plural
import com.raouf.grabit.str
import com.raouf.grabit.ui.components.icon
import com.raouf.grabit.ui.formatBytes
import kotlinx.coroutines.delay

/** What a torrent holds, and which files to take. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentScreen(onBack: () -> Unit, onDownloadStarted: () -> Unit, viewModel: TorrentViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography

    Column(Modifier.fillMaxSize().background(colors.background).navigationBarsPadding()) {
        TopAppBar(
            title = { Text(str(R.string.torrent), style = type.titleLarge) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
        )
        val torrent = state.torrent
        when {
            state.isLoading -> Centered {
                CircularProgressIndicator(Modifier.size(32.dp), color = colors.primary, strokeWidth = 3.dp)
                Text(str(R.string.looking_for_its_sources), style = type.bodyLarge, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            state.error != null -> Centered {
                Icon(Icons.Rounded.Error, null, Modifier.size(40.dp), tint = colors.error)
                Text(state.error.orEmpty(), style = type.bodyLarge, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                TextButton(viewModel::load) { Text(str(R.string.try_again)) }
            }
            state.downloadStarted -> Centered {
                LaunchedEffect(Unit) {
                    delay(700)
                    onDownloadStarted()
                }
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(48.dp), tint = colors.primary)
                Text(plural(R.plurals.downloads_started, state.selected.size), style = type.titleMedium)
            }
            torrent != null -> {
                val files = remember(torrent) { torrent.files.sortedWith(TorrentViewModel.byName) }
                Text(torrent.name, Modifier.padding(horizontal = 16.dp), style = type.titleMedium, color = colors.onBackground, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(str(R.string.x_of_x_chosen, state.selected.size, files.size), style = type.bodyMedium, color = colors.onSurfaceVariant)
                    if (files.size > 1) TextButton(viewModel::toggleAll) { Text(if (state.selected == state.all) str(R.string.choose_none) else str(R.string.choose_all)) }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(files, key = { it.index }) { file -> Entry(file, file.index in state.selected, file.index in state.here) { viewModel.toggle(file.index) } }
                }
                Text(str(R.string.others_see_your_address), Modifier.padding(horizontal = 16.dp), style = type.bodySmall, color = colors.onSurfaceVariant)
                Button(
                    viewModel::downloadSelected, Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
                    enabled = state.selected.isNotEmpty(), shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(20.dp))
                    val label = str(R.string.download)
                    Text(if (state.bytes > 0) str(R.string.download_x, formatBytes(state.bytes)) else label, Modifier.padding(start = 8.dp), style = type.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun Entry(file: TorrentFile, selected: Boolean, here: Boolean, onToggle: () -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox) { onToggle() }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(FileKind.of(file.extension).icon, null, Modifier.size(22.dp), tint = colors.primary)
    }
    Column(Modifier.weight(1f)) {
        Text(file.name, style = MaterialTheme.typography.titleSmall, color = colors.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val notes = listOfNotNull(formatBytes(file.bytes), str(R.string.already_in_your_downloads).takeIf { here })
        Text(notes.joinToString(", "), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
    Checkbox(selected, onCheckedChange = null, Modifier.padding(8.dp))
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally, content,
)
