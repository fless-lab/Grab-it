package com.raouf.grabit.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlin.math.roundToInt

private val SLEEP_MINUTES = listOf(0, 15, 30, 45, 60)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SoundAndPlaybackSheet(state: PlayerExtrasState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val boost = state.boost
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Title("Volume boost")
                Text("${(boost.level * 100).roundToInt()} %", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                boost.level, { boost.set((it * 20).roundToInt() / 20f) },
                Modifier.padding(horizontal = 20.dp), // Away from the edge, where Android listens for "back"
                enabled = boost.available, valueRange = 1f..MAX_BOOST,
            )
            Note(if (boost.available) "Very loud sound can distort and tire your ears." else "This phone doesn't allow boosting the sound.")
            Toggle("Keep playing in the background", state.background, state.onBackground)
            Title("Stop playing after")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SLEEP_MINUTES.forEach { minutes ->
                    Chip(if (minutes == 0) "Never" else "$minutes min", state.sleepMinutes == minutes) { state.onSleep(minutes) }
                }
            }
            Title("Repeat")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val modes = listOf(Player.REPEAT_MODE_OFF to "Off", Player.REPEAT_MODE_ONE to "This one", Player.REPEAT_MODE_ALL to "The whole list")
                modes.filter { it.first != Player.REPEAT_MODE_ALL || state.queue.size > 1 }
                    .forEach { (mode, label) -> Chip(label, state.repeat == mode) { state.onRepeat(mode) } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(state: PlayerExtrasState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Title("Up next")
            Toggle("Play the next one automatically", state.autoNext, state.onAutoNext)
            Toggle("Shuffle", state.shuffle, state.onShuffle)
        }
        LazyColumn(state = rememberLazyListState(maxOf(0, state.index - 1)), modifier = Modifier.padding(top = 8.dp)) {
            itemsIndexed(state.queue) { index, item ->
                val current = index == state.index
                Row(
                    Modifier.fillMaxWidth().clickable { state.onPick(index); onDismiss() }.padding(horizontal = 24.dp, vertical = 8.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(80.dp, 45.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        AsyncImage(item.thumbnail, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    }
                    Text(
                        item.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(label) },
    colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    ),
)

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onChange)
    }

/** What the sheets show and change. */
internal class PlayerExtrasState(
    val boost: SoundBoost,
    val choices: PlayerChoices,
    val queue: List<QueueItem>,
    val index: Int,
    val autoNext: Boolean,
    val shuffle: Boolean,
    val repeat: Int,
    val sleepMinutes: Int,
    val background: Boolean,
    val onPick: (Int) -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onAutoNext: (Boolean) -> Unit,
    val onShuffle: (Boolean) -> Unit,
    val onRepeat: (Int) -> Unit,
    val onSleep: (Int) -> Unit,
    val onBackground: (Boolean) -> Unit,
)
