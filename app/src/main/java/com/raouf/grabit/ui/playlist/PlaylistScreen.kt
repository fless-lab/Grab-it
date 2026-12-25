package com.raouf.grabit.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.raouf.grabit.domain.model.PlaylistEntry
import com.raouf.grabit.ui.components.ChoiceChip
import com.raouf.grabit.ui.player.formatClock
import kotlinx.coroutines.delay

/** Everything a link to a list holds: what to keep of it, and which ones. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistScreen(
    onBack: () -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography

    Column(Modifier.fillMaxSize().background(colors.background).navigationBarsPadding()) {
        TopAppBar(
            title = { Text(state.info?.title ?: "Playlist", style = type.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
        )
        val info = state.info
        when {
            state.isLoading -> Centered {
                CircularProgressIndicator(Modifier.size(32.dp), color = colors.primary, strokeWidth = 3.dp)
                Text("Reading the list", style = type.bodyLarge, color = colors.onSurfaceVariant)
            }
            state.error != null -> Centered {
                Icon(Icons.Rounded.Error, null, Modifier.size(40.dp), tint = colors.error)
                Text(state.error.orEmpty(), style = type.bodyLarge, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                TextButton(viewModel::load) { Text("Try again") }
            }
            state.downloadStarted -> Centered {
                LaunchedEffect(Unit) {
                    delay(700)
                    onBack()
                }
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(48.dp), tint = colors.primary)
                Text(if (state.selected.size == 1) "Download started" else "${state.selected.size} downloads started", style = type.titleMedium)
            }
            info != null -> {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ListFormat.entries.forEach { ChoiceChip(it.label, it == state.format) { viewModel.choose(it) } }
                }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("${state.selected.size} of ${info.entries.size} chosen", style = type.bodyMedium, color = colors.onSurfaceVariant)
                    TextButton(viewModel::toggleAll) { Text(if (state.selected == state.all) "Choose none" else "Choose all") }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                    itemsIndexed(info.entries) { index, entry ->
                        Entry(entry, index + 1, index in state.selected, index in state.here) { viewModel.toggle(index) }
                    }
                    if (info.more) item {
                        Text(
                            "This list is longer: its first ${info.entries.size} are shown.",
                            Modifier.padding(16.dp), style = type.bodyMedium, color = colors.onSurfaceVariant,
                        )
                    }
                }
                Button(
                    viewModel::downloadSelected, Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
                    enabled = state.selected.isNotEmpty(), shape = RoundedCornerShape(14.dp),
                ) {
                    val what = if (state.format == ListFormat.SOUND) "title" else "video"
                    Icon(Icons.Rounded.Download, null, Modifier.size(20.dp))
                    Text(
                        if (state.selected.size == 1) "Download 1 $what" else "Download ${state.selected.size} ${what}s",
                        Modifier.padding(start = 8.dp), style = type.titleSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun Entry(entry: PlaylistEntry, number: Int, selected: Boolean, here: Boolean, onToggle: () -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox) { onToggle() }.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(width = 80.dp, height = 45.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, Modifier.size(20.dp), tint = colors.outline)
        AsyncImage(entry.thumbnail, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
    Column(Modifier.weight(1f)) {
        Text(if (entry.title == entry.url) "Title $number" else entry.title, style = MaterialTheme.typography.bodyLarge, color = colors.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val notes = listOfNotNull(entry.duration?.let { formatClock(it * 1000) }, "Already on this phone".takeIf { here })
        if (notes.isNotEmpty()) Text(notes.joinToString(", "), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
    Checkbox(selected, onCheckedChange = null, Modifier.padding(8.dp))
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally, content,
)
