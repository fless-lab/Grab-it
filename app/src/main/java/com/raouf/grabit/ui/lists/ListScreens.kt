package com.raouf.grabit.ui.lists

import com.raouf.grabit.plural
import com.raouf.grabit.str
import com.raouf.grabit.R
import android.widget.Toast
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.raouf.grabit.data.db.PlayListSummary
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus

private const val MAX_NAME = 60

private fun filesLabel(count: Int) = plural(R.plurals.files, count)

@Composable
fun ListsScreen(onOpen: (Long) -> Unit, viewModel: ListsViewModel = hiltViewModel()) {
    val lists = viewModel.lists.collectAsStateWithLifecycle().value ?: return
    var naming by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
        contentPadding = PaddingValues(16.dp, 14.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text(str(R.string.lists), Modifier.padding(bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge) }
        item { NewListRow { naming = true } }
        items(lists, key = { it.id }) { ListRow(it) { onOpen(it.id) } }
        if (lists.isEmpty()) item {
            Text(
                str(R.string.put_your_videos_and_music_in),
                Modifier.fillMaxWidth().padding(top = 12.dp),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (naming) NameDialog(str(R.string.new_list), "", { naming = false }) { viewModel.create(it); naming = false }
}

/** Offered from a file's menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToListSheet(download: Download, onDismiss: () -> Unit, viewModel: ListsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val lists = viewModel.lists.collectAsStateWithLifecycle().value.orEmpty()
    var naming by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismiss) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(str(R.string.add_to_a_list), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium) }
            item { NewListRow { naming = true } }
            items(lists, key = { it.id }) {
                ListRow(it) {
                    viewModel.add(it.id, download.id)
                    Toast.makeText(context, str(R.string.added_to_x, it.name), Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }
        }
    }
    if (naming) NameDialog(str(R.string.new_list), "", { naming = false }) { viewModel.create(it, download.id); naming = false; onDismiss() }
}

/** Files join the list in the order they are ticked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddFilesSheet(files: List<Download>?, onDismiss: () -> Unit, onAdd: (List<Long>) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(listOf<Long>()) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(str(R.string.add_files), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
        if (files?.isEmpty() == true) Text(
            str(R.string.everything_you_downloaded_is_already_in), Modifier.padding(16.dp, 8.dp, 16.dp, 32.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(files.orEmpty(), key = { it.id }) { file ->
                val ticked = file.id in chosen
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .toggleable(ticked, role = Role.Checkbox) { chosen = if (it) chosen + file.id else chosen - file.id }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Picture(file.picture, if (file.isAudioOnly) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile)
                    Text(
                        file.title, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Checkbox(ticked, null, Modifier.padding(end = 8.dp))
                }
            }
        }
        if (files?.isNotEmpty() == true) Button(
            { onAdd(chosen) }, Modifier.fillMaxWidth().padding(16.dp).height(48.dp), enabled = chosen.isNotEmpty(), shape = RoundedCornerShape(12.dp),
        ) { Text(if (chosen.isEmpty()) str(R.string.choose_files) else str(R.string.add_x, filesLabel(chosen.size))) }
    }
}

@Composable
private fun NewListRow(onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Picture(null, Icons.Rounded.Add)
    Spacer(Modifier.width(12.dp))
    Text(str(R.string.new_list), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ListRow(list: PlayListSummary, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface).clickable(onClick = onClick).padding(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Picture(list.thumbnail, Icons.AutoMirrored.Rounded.QueueMusic)
    Spacer(Modifier.width(12.dp))
    Column {
        Text(list.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(filesLabel(list.count), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Picture(url: String?, icon: ImageVector) = Box(
    Modifier.size(72.dp, 46.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    contentAlignment = Alignment.Center,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    if (url != null) AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it.take(MAX_NAME) }, Modifier.focusRequester(focus), singleLine = true, label = { Text(str(R.string.name)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onName(name) }),
            )
        },
        confirmButton = { TextButton({ onName(name) }, enabled = name.isNotBlank()) { Text(str(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(str(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListDetailScreen(onBack: () -> Unit, onPlay: (Download, listId: Long, shuffle: Boolean) -> Unit, viewModel: ListDetailViewModel = hiltViewModel()) {
    val name by viewModel.name.collectAsStateWithLifecycle()
    val items = viewModel.items.collectAsStateWithLifecycle().value
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    fun playable(file: Download) = file.kind.isMedia && file.status == DownloadStatus.COMPLETED && !file.fileMissing && file.filePath != null

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopAppBar(
            title = { Text(name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back)) } },
            actions = {
                IconButton({ adding = true }) { Icon(Icons.Rounded.Add, str(R.string.add_files)) }
                IconButton({ renaming = true }) { Icon(Icons.Rounded.Edit, str(R.string.rename)) }
                IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, str(R.string.delete_the_list)) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        if (items == null) return@Column
        if (items.isEmpty()) Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp)) {
            Text(str(R.string.this_list_is_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({ adding = true }, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp)) { Text(str(R.string.add_files)) }
        }
        else Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
            val ready = items.filter(::playable)
            Button({ onPlay(ready.first(), viewModel.id, false) }, Modifier.weight(1f).height(48.dp), enabled = ready.isNotEmpty(), shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(str(R.string.play_all))
            }
            FilledTonalButton({ onPlay(ready.random(), viewModel.id, true) }, Modifier.height(48.dp), enabled = ready.size > 1, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Shuffle, null)
                Spacer(Modifier.width(8.dp))
                Text(str(R.string.shuffle))
            }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(items, key = { _, file -> file.id }) { index, file ->
                Row(
                    Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = playable(file)) { onPlay(file, viewModel.id, false) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Picture(file.picture, if (file.isAudioOnly) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(file.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        if (!playable(file)) Text(
                            if (file.fileMissing) str(R.string.file_moved_or_deleted) else str(R.string.not_downloaded_yet),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column {
                        IconButton({ viewModel.swap(file.id, items[index - 1].id) }, Modifier.size(40.dp, 32.dp), enabled = index > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, str(R.string.move_up))
                        }
                        IconButton({ viewModel.swap(file.id, items[index + 1].id) }, Modifier.size(40.dp, 32.dp), enabled = index < items.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, str(R.string.move_down))
                        }
                    }
                    IconButton({ viewModel.remove(file.id) }) { Icon(Icons.Rounded.Close, str(R.string.remove_from_the_list)) }
                }
            }
        }
    }
    if (adding) AddFilesSheet(viewModel.others.collectAsStateWithLifecycle().value, { adding = false }) { viewModel.addAll(it); adding = false }
    if (renaming) NameDialog(str(R.string.rename), name.orEmpty(), { renaming = false }) { viewModel.rename(it); renaming = false }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(str(R.string.delete_this_list)) },
        text = { Text(str(R.string.your_files_stay_on_the_phone)) },
        confirmButton = { TextButton({ deleting = false; viewModel.delete(); onBack() }) { Text(str(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ deleting = false }) { Text(str(R.string.cancel)) } },
    )
}
