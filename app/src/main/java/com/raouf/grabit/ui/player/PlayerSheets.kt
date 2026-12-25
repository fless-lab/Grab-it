package com.raouf.grabit.ui.player

import com.raouf.grabit.percentOf
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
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
                Title(str(R.string.volume_boost))
                Text(percentOf(boost.level), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                boost.level, { boost.set((it * 20).roundToInt() / 20f) },
                Modifier.padding(horizontal = 20.dp), // Away from the edge, where Android listens for "back"
                enabled = boost.available, valueRange = 1f..MAX_BOOST,
            )
            Note(if (boost.available) str(R.string.very_loud_sound_can_distort_and) else str(R.string.this_phone_doesnt_allow_boosting_the))
            if (state.equalizer.bands.isNotEmpty()) EqualizerPart(state.equalizer)
            Toggle(str(R.string.keep_playing_in_the_background), state.background, state.onBackground)
            Title(str(R.string.stop_playing_after))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SLEEP_MINUTES.forEach { minutes ->
                    Chip(if (minutes == 0) str(R.string.never) else str(R.string.x_min, minutes), state.sleepMinutes == minutes) { state.onSleep(minutes) }
                }
            }
            Title(str(R.string.repeat))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val modes = listOf(Player.REPEAT_MODE_OFF to str(R.string.off), Player.REPEAT_MODE_ONE to str(R.string.this_one), Player.REPEAT_MODE_ALL to str(R.string.the_whole_list))
                modes.filter { it.first != Player.REPEAT_MODE_ALL || state.queue.size > 1 }
                    .forEach { (mode, label) -> Chip(label, state.repeat == mode) { state.onRepeat(mode) } }
            }
            Title(str(R.string.repeat_a_passage))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val from = state.loopStart
                val to = state.loopEnd
                Chip(if (from == null) str(R.string.start_here) else str(R.string.from_x, formatClock(from)), from != null, state.onLoopStart)
                Chip(if (to == null) str(R.string.end_here) else str(R.string.to_x, formatClock(to)), to != null, state.onLoopEnd)
                if (from != null || to != null) Chip(str(R.string.clear), false, state.onLoopClear)
            }
        }
    }
}

/** Fills from the middle, where nothing changes, towards more or less. [gain] goes from -1 to 1. */
@Composable
private fun GainTrack(gain: Float) {
    val filled = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
        val middle = Offset(size.width / 2, size.height / 2)
        drawLine(empty, Offset(0f, middle.y), Offset(size.width, middle.y), size.height, StrokeCap.Round)
        val end = if (layoutDirection == LayoutDirection.Rtl) -gain else gain
        if (gain != 0f) drawLine(filled, middle, Offset(middle.x + middle.x * end, middle.y), size.height, StrokeCap.Round)
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun EqualizerPart(equalizer: SoundEqualizer) {
    Title(str(R.string.equalizer))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EqPreset.entries.forEach { Chip(str(it.label), equalizer.preset == it) { equalizer.use(it) } }
    }
    equalizer.bands.forEachIndexed { index, band ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (band.hz >= 1000) "${(band.hz / 1000f).roundToInt()} kHz" else "${band.hz} Hz", Modifier.width(60.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                band.gain.toFloat(), { equalizer.set(index, (it / 100).roundToInt() * 100) }, Modifier.weight(1f).height(40.dp),
                valueRange = -equalizer.limit.toFloat()..equalizer.limit.toFloat(),
                thumb = { Box(Modifier.size(18.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) },
                track = { GainTrack(band.gain / equalizer.limit.toFloat()) },
            )
            Text(if (band.gain == 0) "0 dB" else "%+d dB".format(band.gain / 100), Modifier.width(56.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubtitlesSheet(state: PlayerExtrasState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), Arrangement.spacedBy(6.dp)) {
            Title(str(R.string.subtitles))
            Note(state.subtitleFile ?: str(R.string.you_can_add_a_file_from))
            Button({ onDismiss(); state.onPickSubtitles() }) { Text(if (state.subtitleFile == null) str(R.string.open_a_file) else str(R.string.open_another_file)) }
            Step(str(R.string.size), percentOf(state.subtitleSize), { state.onSubtitleSize(state.subtitleSize - 0.1f) }) { state.onSubtitleSize(state.subtitleSize + 0.1f) }
            if (state.subtitleFile != null) {
                Step(str(R.string.timing), if (state.subtitleDelay == 0L) "0 s" else "%+.1f s".format(state.subtitleDelay / 1000f), { state.onSubtitleDelay(state.subtitleDelay - 500) }) { state.onSubtitleDelay(state.subtitleDelay + 500) }
                Note(str(R.string.press_if_the_words_come_too))
            }
        }
    }
}

@Composable
private fun Step(label: String, value: String, onLess: () -> Unit, onMore: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    IconButton(onLess) { Icon(Icons.Rounded.Remove, "$label: less") }
    Text(value, Modifier.width(72.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    IconButton(onMore) { Icon(Icons.Rounded.Add, "$label: more") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(state: PlayerExtrasState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Title(str(R.string.up_next))
            Toggle(str(R.string.play_the_next_one_automatically), state.autoNext, state.onAutoNext)
            Toggle(str(R.string.shuffle), state.shuffle, state.onShuffle)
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
    val equalizer: SoundEqualizer,
    val loopStart: Long?,
    val loopEnd: Long?,
    val onLoopStart: () -> Unit,
    val onLoopEnd: () -> Unit,
    val onLoopClear: () -> Unit,
    /** The name of the file the user added, if any. Only such a file can be moved in time. */
    val subtitleFile: String?,
    val subtitleSize: Float,
    val subtitleDelay: Long,
    val onPickSubtitles: () -> Unit,
    val onSubtitleSize: (Float) -> Unit,
    val onSubtitleDelay: (Long) -> Unit,
    val onCapture: (() -> Unit)?,
    /** Set while a download is watched before its end. */
    val watch: com.raouf.grabit.watch.WatchView?,
    val onResumeDownload: () -> Unit,
)
