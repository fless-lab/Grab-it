package com.raouf.grabit.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.linkIn
import com.raouf.grabit.ui.components.DeleteBackground
import com.raouf.grabit.ui.components.DeleteDialog
import com.raouf.grabit.ui.components.DownloadActions
import com.raouf.grabit.ui.components.DownloadListItem
import com.raouf.grabit.ui.components.PlaylistGroupCard
import com.raouf.grabit.ui.components.UrlInputBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToPreview: (url: String) -> Unit,
    onSearch: (words: String) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToBrowser: () -> Unit = {},
    onNavigateToSafeZone: () -> Unit = {},
    onPlay: (Download) -> Unit,
    onWatchOnline: (Download) -> Unit,
    onNavigateToPlaylistDetail: (playlistId: String) -> Unit = {},
    clipboardUrl: String? = null,
    onDismissClipboard: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val currentTab by viewModel.tab.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val engineBroken by viewModel.engineBroken.collectAsStateWithLifecycle()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    val displayList = remember(items, searchQuery) { items?.filter { it.matches(searchQuery.trim()) } }

    var urlInput by rememberSaveable { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }
    var playlistToDelete by remember { mutableStateOf<DownloadItem.PlaylistGroup?>(null) }

    // Clipboard auto-detect: show snackbar with "Download" action
    LaunchedEffect(clipboardUrl) {
        if (!clipboardUrl.isNullOrBlank()) {
            val result = snackbarHostState.showSnackbar(
                message = "Video link detected",
                actionLabel = "Download",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) onNavigateToPreview(clipboardUrl)
            onDismissClipboard()
        }
    }

    playlistToDelete?.let { group ->
        DeleteDialog(
            title = "Delete playlist?",
            name = "${group.title} (${group.totalCount} videos)",
            hasFiles = group.completedCount > 0,
            onConfirm = { withFiles ->
                viewModel.deletePlaylistGroup(group.downloads, withFiles)
                playlistToDelete = null
            },
            onDismiss = { playlistToDelete = null },
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Top bar
        TopAppBar(
            title = {
                if (searchVisible) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search downloads...") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = "Grab'it",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            },
            actions = {
                IconButton(onClick = {
                    if (searchVisible) {
                        searchQuery = ""
                        searchVisible = false
                    } else {
                        searchVisible = true
                    }
                }) {
                    Icon(
                        if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!searchVisible) {
                    IconButton(onClick = onNavigateToSafeZone) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = "Safe Zone",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onNavigateToBrowser) {
                        Icon(
                            Icons.Rounded.Language,
                            contentDescription = "Browser",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )

        // URL input
        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
            UrlInputBar(
                url = urlInput,
                onUrlChange = { urlInput = it },
                onSubmit = {
                    if (urlInput.isNotBlank()) {
                        linkIn(urlInput)?.let(onNavigateToPreview) ?: onSearch(urlInput.trim())
                        urlInput = ""
                    }
                },
            )
        }

        if (engineBroken) EngineBanner(viewModel::retryEngine)

        Spacer(Modifier.height(12.dp))

        // Tabs
        val tabs = listOf("All", "Active", "Done")
        TabRow(
            selectedTabIndex = currentTab.ordinal,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[currentTab.ordinal]),
                    color = MaterialTheme.colorScheme.primary,
                    height = 2.dp,
                )
            },
            divider = {},
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = currentTab.ordinal == index,
                    onClick = { viewModel.setTab(HomeTab.entries[index]) },
                    text = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    },
                    selectedContentColor = MaterialTheme.colorScheme.onBackground,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        DownloadList(
            items = displayList,
            searching = searchQuery.isNotBlank(),
            tab = currentTab,
            actions = viewModel.actions,
            onPlay = onPlay,
            onWatchOnline = onWatchOnline,
            onOpenPlaylist = onNavigateToPlaylistDetail,
            onDeletePlaylist = { playlistToDelete = it },
        )
    }

    SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier.align(Alignment.BottomCenter),
    ) { data ->
        Snackbar(
            snackbarData = data,
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shape = RoundedCornerShape(12.dp),
        )
    }
    } // Box
}

private fun DownloadItem.matches(query: String): Boolean = query.isEmpty() || when (this) {
    is DownloadItem.Single -> download.title.contains(query, ignoreCase = true) ||
        download.source.displayName.contains(query, ignoreCase = true)
    is DownloadItem.PlaylistGroup -> title.contains(query, ignoreCase = true) ||
        downloads.any { it.title.contains(query, ignoreCase = true) }
}

private val DownloadItem.key: String
    get() = when (this) {
        is DownloadItem.Single -> "s_${download.id}"
        is DownloadItem.PlaylistGroup -> "p_$playlistId"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadList(
    items: List<DownloadItem>?,
    searching: Boolean,
    tab: HomeTab,
    actions: DownloadActions,
    onPlay: (Download) -> Unit,
    onWatchOnline: (Download) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onDeletePlaylist: (DownloadItem.PlaylistGroup) -> Unit,
) {
    if (items == null) return
    if (items.isEmpty()) {
        EmptyState(searching, tab)
        return
    }
    val listState = rememberLazyListState()
    val newest = items.first().key
    var lastNewest by rememberSaveable(tab) { mutableStateOf(newest) }
    LaunchedEffect(newest) {
        if (newest != lastNewest) {
            lastNewest = newest
            listState.animateScrollToItem(0)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items, key = { it.key }) { item ->
            when (item) {
                is DownloadItem.Single ->
                    DownloadListItem(item.download, actions, onPlay, onWatchOnline, Modifier.animateItem())
                is DownloadItem.PlaylistGroup -> {
                    val swipe = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) onDeletePlaylist(item)
                            false
                        },
                    )
                    SwipeToDismissBox(
                        state = swipe,
                        backgroundContent = { DeleteBackground() },
                        enableDismissFromStartToEnd = false,
                        modifier = Modifier.animateItem(),
                    ) {
                        PlaylistGroupCard(group = item, onClick = { onOpenPlaylist(item.playlistId) })
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineBanner(onRetry: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
            .padding(start = 16.dp, end = 4.dp),
    ) {
        Text(
            "The download engine didn't start.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text("Restart it") }
    }
}

@Composable
private fun EmptyState(searching: Boolean, tab: HomeTab) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudDownload,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = when {
                searching -> "Nothing matches your search"
                tab == HomeTab.ACTIVE -> "Nothing in progress"
                else -> "No downloads yet"
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (searching) "Try another word" else "Share a link to Grab'it or paste one above",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
    }
}
