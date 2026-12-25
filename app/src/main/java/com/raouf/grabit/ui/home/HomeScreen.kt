package com.raouf.grabit.ui.home

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.raouf.grabit.plural
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.linkIn
import com.raouf.grabit.ui.components.DeleteBackground
import com.raouf.grabit.ui.components.DeleteDialog
import com.raouf.grabit.ui.components.DownloadListItem
import com.raouf.grabit.ui.components.PlaylistGroupCard
import com.raouf.grabit.ui.components.UrlInputBar

@Composable
fun HomeScreen(
    onNavigateToPreview: (url: String) -> Unit,
    onSearch: (words: String) -> Unit,
    onNavigateToBrowser: () -> Unit,
    onNavigateToSafeZone: () -> Unit,
    onPlay: (Download) -> Unit,
    onWatch: (Download) -> Unit,
    onNavigateToPlaylistDetail: (playlistId: String) -> Unit,
    clipboardUrl: String? = null,
    onDismissClipboard: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val library = viewModel.library.collectAsStateWithLifecycle().value
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val engineBroken by viewModel.engineBroken.collectAsStateWithLifecycle()

    // null: the title is shown instead of the field that looks through the downloads
    var lookingFor by rememberSaveable { mutableStateOf<String?>(null) }
    val query = lookingFor.orEmpty().trim()
    var input by rememberSaveable { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }
    var playlistToDelete by remember { mutableStateOf<DownloadItem.PlaylistGroup?>(null) }

    LaunchedEffect(clipboardUrl) {
        if (clipboardUrl.isNullOrBlank()) return@LaunchedEffect
        val answer = snackbar.showSnackbar(str(R.string.you_copied_a_video_link), str(R.string.download), duration = SnackbarDuration.Long)
        if (answer == SnackbarResult.ActionPerformed) onNavigateToPreview(clipboardUrl)
        onDismissClipboard()
    }

    playlistToDelete?.let { group ->
        DeleteDialog(
            title = str(R.string.delete_playlist),
            name = str(R.string.name_and_count, group.title, plural(R.plurals.files, group.totalCount)),
            hasFiles = group.completedCount > 0,
            onConfirm = { withFiles -> viewModel.deletePlaylistGroup(group.downloads, withFiles); playlistToDelete = null },
            onDismiss = { playlistToDelete = null },
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun LazyListScope.rows(items: List<DownloadItem>) = items(items, key = { it.key }) { item ->
        when (item) {
            is DownloadItem.Single -> DownloadListItem(item.download, viewModel.actions, onPlay, onWatch, Modifier.animateItem())
            is DownloadItem.PlaylistGroup -> SwipeToDismissBox(
                state = rememberSwipeToDismissBoxState(
                    confirmValueChange = { if (it == SwipeToDismissBoxValue.EndToStart) playlistToDelete = item; false },
                ),
                backgroundContent = { DeleteBackground() }, enableDismissFromStartToEnd = false, modifier = Modifier.animateItem(),
            ) { PlaylistGroupCard(item, onClick = { onNavigateToPlaylistDetail(item.playlistId) }) }
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Header(lookingFor, { lookingFor = it }, onNavigateToSafeZone)
            UrlInputBar(
                url = input, onUrlChange = { input = it }, modifier = Modifier.padding(horizontal = 16.dp),
                onSubmit = { text ->
                    if (text.isNotBlank()) {
                        linkIn(text)?.let(onNavigateToPreview) ?: onSearch(text.trim())
                        input = ""
                    }
                },
            )
            if (engineBroken) EngineBanner(viewModel::retryEngine)

            if (library == null) return@Column
            if (library.isEmpty && filter == HomeFilter.ALL) {
                Welcome(onNavigateToBrowser)
                return@Column
            }
            val coming = library.coming.filter { it.matches(query) }
            val here = library.here.filter { it.matches(query) }
            val listState = rememberLazyListState()
            val newest = coming.firstOrNull()?.key
            LaunchedEffect(newest) { if (newest != null) listState.animateScrollToItem(0) }
            LazyColumn(state = listState, contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "filters") { Filters(HomeFilter.entries.filter { it != HomeFilter.OTHERS || library.hasOthers || it == filter }, filter, viewModel::setFilter, sort, viewModel::setSort) }
                val (stopped, moving) = coming.partition { item -> item.files.all { it.status == DownloadStatus.FAILED } }
                if (moving.isNotEmpty()) {
                    val files = moving.flatMap { it.files }
                    item(key = "coming") {
                        SectionTitle(str(R.string.on_the_way)) {
                            val label = when {
                                files.any { it.status.canPause } -> str(R.string.pause_all)
                                files.any { it.status == DownloadStatus.PAUSED } -> str(R.string.resume_all)
                                else -> null
                            }
                            if (label != null && files.size > 1) TextButton({ viewModel.pauseOrResume(moving) }) { Text(label) }
                        }
                    }
                    rows(moving)
                }
                if (stopped.isNotEmpty()) {
                    item(key = "stopped") { SectionTitle(str(R.string.not_finished)) }
                    rows(stopped)
                }
                if (here.isNotEmpty()) {
                    item(key = "here") { SectionTitle(str(R.string.on_this_phone)) }
                    rows(here)
                }
                if (coming.isEmpty() && here.isEmpty()) item(key = "none") {
                    Text(
                        if (query.isEmpty()) str(filter.none) else str(R.string.none_of_your_downloads_matches_x, query),
                        Modifier.padding(vertical = 32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) { Snackbar(it, shape = RoundedCornerShape(14.dp)) }
    }
}

@Composable
private fun Header(lookingFor: String?, onLookFor: (String?) -> Unit, onSafeZone: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).heightIn(min = 60.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (lookingFor == null) {
        Text("Grab'it", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        IconButton({ onLookFor("") }) { Icon(Icons.Rounded.Search, str(R.string.search_my_downloads)) }
        IconButton(onSafeZone) { Icon(Icons.Rounded.Lock, str(R.string.safe_zone)) }
    } else {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        TextField(
            lookingFor, onLookFor, Modifier.weight(1f).focusRequester(focus), singleLine = true,
            placeholder = { Text(str(R.string.search_my_downloads)) },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = MaterialTheme.colorScheme.primary, unfocusedIndicatorColor = MaterialTheme.colorScheme.outline,
            ),
        )
        IconButton({ onLookFor(null) }) { Icon(Icons.Rounded.Close, str(R.string.close_the_search)) }
    }
}

@Composable
private fun Filters(shown: List<HomeFilter>, filter: HomeFilter, onFilter: (HomeFilter) -> Unit, sort: HomeSort, onSort: (HomeSort) -> Unit) {
    var sorting by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { shown.forEach {
            FilterChip(
                it == filter, { onFilter(it) }, { Text(str(it.label), style = MaterialTheme.typography.labelLarge) }, shape = RoundedCornerShape(12.dp),
                border = null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface, labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer, selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            )
        } }
        Box {
            IconButton({ sorting = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, str(R.string.sort), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            DropdownMenu(sorting, { sorting = false }) {
                HomeSort.entries.forEach {
                    DropdownMenuItem(
                        { Text(str(it.label)) }, { onSort(it); sorting = false },
                        trailingIcon = { if (it == sort) Icon(Icons.Rounded.Check, str(R.string.current_choice), tint = MaterialTheme.colorScheme.primary) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, action: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        action()
    }

private fun DownloadItem.matches(query: String): Boolean = query.isEmpty() || when (this) {
    is DownloadItem.Single -> download.title.contains(query, ignoreCase = true) || download.siteName.contains(query, ignoreCase = true)
    is DownloadItem.PlaylistGroup -> title.contains(query, ignoreCase = true) || downloads.any { it.title.contains(query, ignoreCase = true) }
}

private val DownloadItem.key: String
    get() = when (this) {
        is DownloadItem.Single -> "s_${download.id}"
        is DownloadItem.PlaylistGroup -> "p_$playlistId"
    }

@Composable
private fun EngineBanner(onRetry: () -> Unit) = Row(
    Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp).fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
        .padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(str(R.string.the_download_engine_didnt_start), Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    TextButton(onRetry) { Text(str(R.string.restart_it)) }
}

/** Shown until the first download: the three ways to start one. */
@Composable
private fun Welcome(onBrowse: () -> Unit) = Column(Modifier.fillMaxSize().padding(24.dp, 32.dp, 24.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
    Text(str(R.string.get_your_first_video), style = MaterialTheme.typography.headlineSmall)
    Way(Icons.Rounded.ContentPaste, str(R.string.copy_a_link_in_any_app))
    Way(Icons.Rounded.Share, str(R.string.in_youtube_tiktok_or_facebook_press))
    Way(Icons.Rounded.Explore, str(R.string.or_open_a_site_here_and))
    OutlinedButton(onBrowse, Modifier.padding(start = 40.dp), shape = RoundedCornerShape(12.dp)) { Text(str(R.string.open_the_browser)) }
}

@Composable
private fun Way(icon: ImageVector, text: String) = Row {
    Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.width(16.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge)
}
