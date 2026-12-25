package com.raouf.grabit.ui.player

import androidx.compose.ui.text.style.TextAlign
import com.raouf.grabit.percentOf
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material.icons.rounded.PhotoCamera
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private const val SKIP_MS = 10_000L
private const val HIDE_AFTER_MS = 3_500L
private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** "1:02:09", "4:05". */
internal fun formatClock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s % 3600 / 60, s % 60)
    else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

/** What the controls show; refreshed by the player's own events, and by a clock for the position. */
private class PlayerUi(player: Player) {
    var playing by mutableStateOf(player.isPlaying)
    var wantsToPlay by mutableStateOf(player.playWhenReady)
    var buffering by mutableStateOf(false)
    var ended by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var buffered by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    var tracks by mutableStateOf(Tracks.EMPTY)

    fun read(p: Player) {
        playing = p.isPlaying
        wantsToPlay = p.playWhenReady
        buffering = p.playbackState == Player.STATE_BUFFERING
        ended = p.playbackState == Player.STATE_ENDED
        position = p.currentPosition.coerceAtLeast(0)
        buffered = p.bufferedPosition.coerceAtLeast(0)
        duration = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        speed = p.playbackParameters.speed
        tracks = p.currentTracks
    }
}

@Composable
private fun rememberPlayerUi(player: Player): PlayerUi {
    val ui = remember(player) { PlayerUi(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = ui.read(player)
        }
        player.addListener(listener)
        ui.read(player)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player, ui.playing) {
        while (true) {
            ui.read(player)
            delay(if (ui.playing) 250 else 1_000)
        }
    }
    return ui
}

private fun Player.skip(ms: Long) {
    val end = duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
    seekTo((currentPosition + ms).coerceIn(0, end))
}

private fun Player.togglePlay() {
    if (playbackState == Player.STATE_ENDED) seekTo(0)
    if (playWhenReady && playbackState != Player.STATE_ENDED) pause() else play()
}

/** Everything drawn over a video: gestures, buttons and the seek bar. */
@Composable
internal fun VideoControls(
    activity: ComponentActivity,
    player: Player,
    title: String,
    extras: PlayerExtrasState,
    filled: Boolean,
    onBack: () -> Unit,
    onPip: (() -> Unit)?,
    onToggleFill: () -> Unit,
    onRotate: () -> Unit,
    onVisibility: (Boolean) -> Unit,
) {
    val ui = rememberPlayerUi(player)
    var visible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf<String?>(null) }
    var fast by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }

    LaunchedEffect(visible, ui.playing, menuOpen, sheet, touches) {
        if (visible && ui.playing && !menuOpen && sheet == null) {
            delay(HIDE_AFTER_MS)
            visible = false
        }
    }
    LaunchedEffect(visible) { onVisibility(visible) }
    val limit = extras.watch?.availableMs
    fun forward(): Boolean {
        val there = limit == null || player.currentPosition + SKIP_MS < limit
        if (there) player.skip(SKIP_MS) else hint = str(R.string.not_downloaded_yet)
        return there
    }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(900)
            hint = null
        }
    }

    // The gestures outlive the state they were set up with
    val jump by rememberUpdatedState(::forward)
    Box(
        Modifier
            .fillMaxSize()
            // Any touch, buttons included, keeps the controls on screen
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); touches++ } },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (locked) Modifier.pointerInput(Unit) { detectTapGestures { visible = !visible } }
                    else Modifier
                        .pointerInput(player) {
                            var before = 1f
                            detectTapGestures(
                                onPress = {
                                    tryAwaitRelease()
                                    if (fast) {
                                        fast = false
                                        player.setPlaybackSpeed(before)
                                    }
                                },
                                onLongPress = {
                                    if (player.isPlaying) {
                                        before = player.playbackParameters.speed
                                        fast = true
                                        player.setPlaybackSpeed(2f)
                                    }
                                },
                                onDoubleTap = { at ->
                                    when {
                                        at.x < size.width / 3f -> { player.skip(-SKIP_MS); hint = "−10 s" }
                                        at.x > size.width * 2 / 3f -> if (jump()) hint = "+10 s"
                                        else -> player.togglePlay()
                                    }
                                },
                                onTap = { visible = !visible },
                            )
                        }
                        .slideAdjust(activity, extras.boost) { hint = it },
                ),
        )

        AnimatedVisibility(visible && !locked, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                Box(Modifier.fillMaxSize().stableBarsPadding()) {
                    TopBar(title, onBack, onPip, { sheet = Sheet.QUEUE }.takeIf { extras.queue.size > 1 }, extras.onCapture, Modifier.align(Alignment.TopCenter))
                    CenterButtons(player, ui, extras, Modifier.align(Alignment.Center)) { forward() }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        extras.watch?.let { WatchLine(it, extras.onResumeDownload, Modifier.padding(horizontal = 16.dp)) }
                        SeekBar(player, ui, limit, Modifier.padding(horizontal = 16.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ControlButton(Icons.Rounded.LockOpen, str(R.string.lock_the_controls)) { locked = true }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ControlButton(Icons.Rounded.Tune, str(R.string.sound_and_playback)) { sheet = Sheet.SOUND }
                                SpeedMenu(player, ui) { menuOpen = it }
                                TrackMenu(player, ui, extras.choices, C.TRACK_TYPE_TEXT, Icons.Rounded.ClosedCaption, str(R.string.subtitles), { sheet = Sheet.SUBTITLES }) { menuOpen = it }
                                TrackMenu(player, ui, extras.choices, C.TRACK_TYPE_AUDIO, Icons.Rounded.Audiotrack, str(R.string.audio_track)) { menuOpen = it }
                                ControlButton(Icons.Rounded.AspectRatio, if (filled) str(R.string.show_the_whole_picture) else str(R.string.fill_the_screen), onClick = onToggleFill)
                                ControlButton(Icons.Rounded.ScreenRotation, str(R.string.rotate), onClick = onRotate)
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(visible && locked, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().stableBarsPadding().padding(4.dp)) {
                ControlButton(Icons.Rounded.Lock, str(R.string.unlock_the_controls), Modifier.align(Alignment.BottomStart)) { locked = false }
            }
        }
        // A black or silent film must not look like a fault of the file; the note about sound leaves with the buttons
        unreadable(ui.tracks)?.let { missing ->
            if (missing == Unreadable.PICTURE || visible) Text(
                str(if (missing == Unreadable.PICTURE) R.string.this_phone_cant_show_the_picture else R.string.this_phone_cant_play_the_sound),
                Modifier.align(Alignment.TopCenter).stableBarsPadding().padding(top = 72.dp, start = 24.dp, end = 24.dp),
                color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
        }
        if (ui.buffering && ui.wantsToPlay && !(visible && !locked)) Buffering(Modifier.align(Alignment.Center))
        // Everything that arrived has been watched
        if (ui.buffering && ui.wantsToPlay && limit != null && ui.position > limit - 5_000) Hint(caughtUp(extras.watch))
        else
        (if (fast) "2×" else hint)?.let { Hint(it) }
    }
    Sheets(sheet, extras) { sheet = null }
}

internal enum class Unreadable { PICTURE, SOUND }

/** What the file holds but this phone has no way to decode. */
internal fun unreadable(tracks: Tracks): Unreadable? {
    fun lost(type: Int) = tracks.containsType(type) && !tracks.isTypeSupported(type, true)
    return when {
        lost(C.TRACK_TYPE_VIDEO) -> Unreadable.PICTURE
        lost(C.TRACK_TYPE_AUDIO) -> Unreadable.SOUND
        else -> null
    }
}

private enum class Sheet { SOUND, QUEUE, SUBTITLES }

@Composable
private fun Sheets(sheet: Sheet?, extras: PlayerExtrasState, onDismiss: () -> Unit) = when (sheet) {
    Sheet.SOUND -> SoundAndPlaybackSheet(extras, onDismiss)
    Sheet.QUEUE -> QueueSheet(extras, onDismiss)
    Sheet.SUBTITLES -> SubtitlesSheet(extras, onDismiss)
    null -> Unit
}

/** The audio player's controls: always visible, no gestures. */
@Composable
internal fun AudioControls(player: Player, extras: PlayerExtrasState, modifier: Modifier = Modifier) {
    val ui = rememberPlayerUi(player)
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        extras.watch?.let { WatchLine(it, extras.onResumeDownload, Modifier.padding(horizontal = 24.dp)) }
        SeekBar(player, ui, extras.watch?.availableMs, Modifier.padding(horizontal = 24.dp))
        CenterButtons(player, ui, extras, Modifier.padding(vertical = 8.dp)) { player.skip(SKIP_MS) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ControlButton(Icons.Rounded.Tune, str(R.string.sound_and_playback)) { sheet = Sheet.SOUND }
            SpeedMenu(player, ui) {}
            if (extras.queue.size > 1) ControlButton(Icons.AutoMirrored.Rounded.QueueMusic, str(R.string.up_next)) { sheet = Sheet.QUEUE }
        }
    }
    Sheets(sheet, extras) { sheet = null }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, onPip: (() -> Unit)?, onQueue: (() -> Unit)?, onCapture: (() -> Unit)?, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        ControlButton(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back), onClick = onBack)
        Text(
            title, Modifier.weight(1f).padding(horizontal = 4.dp), color = Color.White,
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        onCapture?.let { ControlButton(Icons.Rounded.PhotoCamera, str(R.string.save_this_picture), onClick = it) }
        onQueue?.let { ControlButton(Icons.AutoMirrored.Rounded.QueueMusic, str(R.string.up_next), onClick = it) }
        onPip?.let { ControlButton(Icons.Rounded.PictureInPictureAlt, str(R.string.picture_in_picture), onClick = it) }
    }
}

@Composable
private fun CenterButtons(player: Player, ui: PlayerUi, extras: PlayerExtrasState, modifier: Modifier, onForward: () -> Unit) {
    val several = extras.queue.size > 1
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (several) 14.dp else 28.dp), verticalAlignment = Alignment.CenterVertically) {
        if (several) ControlButton(Icons.Rounded.SkipPrevious, str(R.string.previous), iconSize = 36.dp, onClick = extras.onPrevious)
        ControlButton(Icons.Rounded.Replay10, str(R.string.back_10_seconds), iconSize = 36.dp) { player.skip(-SKIP_MS) }
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            if (ui.buffering && ui.wantsToPlay) {
                CircularProgressIndicator(Modifier.size(32.dp), color = Color.Black, strokeWidth = 3.dp)
            } else {
                val icon = when {
                    ui.ended -> Icons.Rounded.Replay
                    ui.wantsToPlay -> Icons.Rounded.Pause
                    else -> Icons.Rounded.PlayArrow
                }
                val label = if (ui.ended) str(R.string.play_again) else if (ui.wantsToPlay) str(R.string.pause) else str(R.string.play)
                IconButton({ player.togglePlay() }, Modifier.fillMaxSize()) {
                    Icon(icon, label, Modifier.size(40.dp), tint = Color.Black)
                }
            }
        }
        ControlButton(Icons.Rounded.Forward10, str(R.string.forward_10_seconds), iconSize = 36.dp, onClick = onForward)
        if (several) ControlButton(Icons.Rounded.SkipNext, str(R.string.next), iconSize = 36.dp, onClick = extras.onNext)
    }
}

@Composable
private fun SeekBar(player: Player, ui: PlayerUi, limitMs: Long?, modifier: Modifier) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val total = ui.duration.toFloat()
    val shown = dragged ?: if (total > 0) (ui.position / total).coerceIn(0f, 1f) else 0f
    val accent = MaterialTheme.colorScheme.primary
    val here = if (limitMs == null || total <= 0) null else (limitMs / total).coerceIn(shown.coerceAtMost(1f), 1f)
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatClock((shown * total).toLong()), color = Color.White, style = MaterialTheme.typography.labelMedium)
            Text(formatClock(ui.duration), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = shown,
            onValueChange = { dragged = if (here == null) it else it.coerceAtMost(here) },
            onValueChangeFinished = {
                dragged?.let { player.seekTo((it * total).toLong()); ui.position = (it * total).toLong() }
                dragged = null
            },
            // What has arrived is brighter than what is still to come
            modifier = Modifier.systemGestureExclusion().drawBehind {
                if (here != null) {
                    val thick = 16.dp.toPx()
                    drawRoundRect(Color.White.copy(alpha = 0.3f), Offset(0f, (size.height - thick) / 2), Size(size.width * here, thick), CornerRadius(thick / 2))
                }
            },
            enabled = total > 0,
            colors = SliderDefaults.colors(
                thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Color.White.copy(alpha = 0.25f),
            ),
        )
    }
}

@Composable
private fun SpeedMenu(player: Player, ui: PlayerUi, onOpen: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun show(value: Boolean) { open = value; onOpen(value) }
    Box {
        TextButton({ show(true) }) { Text(speedLabel(ui.speed), color = Color.White) }
        DropdownMenu(open, { show(false) }) {
            SPEEDS.forEach { speed ->
                Choice(speedLabel(speed), speed == ui.speed) { player.setPlaybackSpeed(speed); show(false) }
            }
        }
    }
}

private fun speedLabel(speed: Float) = "${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()}×"

/** Shown only when there is something to choose, or something more to offer. */
@Composable
private fun TrackMenu(player: Player, ui: PlayerUi, choices: PlayerChoices, type: Int, icon: ImageVector, label: String, onMore: (() -> Unit)? = null, onOpen: (Boolean) -> Unit) {
    val groups = ui.tracks.groups.filter { it.type == type && it.isSupported }
    val isText = type == C.TRACK_TYPE_TEXT
    if (groups.size < 2 && onMore == null) return
    if (groups.isEmpty() && onMore != null) return ControlButton(icon, label, onClick = onMore)
    var open by remember { mutableStateOf(false) }
    fun show(value: Boolean) { open = value; onOpen(value) }
    fun select(group: Tracks.Group?) {
        val builder = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, group == null)
        if (group == null) builder.clearOverridesOfType(type)
        else builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        // Kept for the next videos too
        val language = group?.getTrackFormat(0)?.language
        if (group == null || language != null) choices.remember(type, language)
        if (language != null) {
            if (isText) builder.setPreferredTextLanguage(language) else builder.setPreferredAudioLanguage(language)
        }
        player.trackSelectionParameters = builder.build()
        show(false)
    }
    Box {
        ControlButton(icon, label) { show(true) }
        DropdownMenu(open, { show(false) }) {
            if (isText) Choice(str(R.string.off), groups.none { it.isSelected }) { select(null) }
            groups.forEachIndexed { index, group ->
                val format = group.getTrackFormat(0)
                val language = format.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage }
                Choice(format.label ?: language ?: "$label ${index + 1}", group.isSelected) { select(group) }
            }
            onMore?.let { Choice(str(R.string.file_size_and_timing), false) { show(false); it() } }
        }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) }, onClick = onClick,
        trailingIcon = { if (selected) Icon(Icons.Rounded.Check, str(R.string.selected), tint = MaterialTheme.colorScheme.primary) },
    )
}

@Composable
private fun ControlButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, iconSize: Dp = 24.dp, onClick: () -> Unit) {
    IconButton(onClick, modifier) { Icon(icon, label, Modifier.size(iconSize), tint = Color.White) }
}

@Composable
private fun Buffering(modifier: Modifier) = CircularProgressIndicator(modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)

@Composable
private fun BoxScope.Hint(text: String) {
    Text(
        text, color = Color.White, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.align(Alignment.TopCenter).stableBarsPadding().padding(top = 72.dp)
            .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Room for the system bars even while they are hidden, so that the buttons don't jump as they fade. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Modifier.stableBarsPadding() = windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout))

/** Slide up or down: brightness on the left half, sound on the right, boosted past the phone's maximum. Edges are left to the system's own gestures. */
private fun Modifier.slideAdjust(activity: ComponentActivity, boost: SoundBoost, onHint: (String) -> Unit) = pointerInput(activity) {
    val audio = activity.getSystemService(AudioManager::class.java)
    var level = -1f
    var bright = false
    detectVerticalDragGestures(
        onDragStart = { at ->
            bright = at.x < size.width / 2f
            level = when {
                at.y < size.height * 0.12f || at.y > size.height * 0.88f -> -1f
                bright -> activity.window.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f
                boost.level > 1f -> boost.level
                else -> audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
            }
        },
    ) { change, amount ->
        if (level < 0f) return@detectVerticalDragGestures
        change.consume()
        level = (level - amount / (size.height * 0.7f)).coerceIn(0f, if (bright || !boost.available) 1f else MAX_BOOST)
        val percent = percentOf(level)
        if (bright) {
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }
            onHint(str(R.string.brightness_x, percent))
        } else {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level.coerceAtMost(1f) * max).roundToInt(), 0)
            boost.set(level)
            onHint(if (level > 1f) str(R.string.boost_x, percent) else str(R.string.volume_x, percent))
        }
    }
}
