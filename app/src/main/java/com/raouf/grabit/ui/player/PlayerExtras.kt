package com.raouf.grabit.ui.player

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.log10
import kotlin.random.Random
import kotlin.math.roundToInt

const val MAX_BOOST = 3f

/** Every item once, the one now playing first: a random order that put it last would leave nothing to go on with. */
internal fun shuffledFrom(current: Int, count: Int, random: Random = Random.Default): IntArray =
    if (current !in 0 until count) (0 until count).shuffled(random).toIntArray()
    else intArrayOf(current) + (0 until count).filter { it != current }.shuffled(random)

/** Gain for a sound [level] times louder, in the hundredths of a decibel Android expects. */
internal fun boostGain(level: Float): Int = (2000 * log10(level.coerceIn(1f, MAX_BOOST))).roundToInt()

/** Makes quiet videos louder than the phone's own maximum. Back to normal for every new opening, to spare ears. */
@OptIn(UnstableApi::class)
class SoundBoost(private val player: ExoPlayer) : Player.Listener {

    var level by mutableFloatStateOf(1f)
        private set
    var available by mutableStateOf(true)
        private set
    private var effect: LoudnessEnhancer? = null
    private var session = C.AUDIO_SESSION_ID_UNSET

    init { player.addListener(this) }

    fun set(value: Float) {
        level = value.coerceIn(1f, MAX_BOOST)
        apply()
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        release()
        apply()
    }

    private fun apply() {
        if (level == 1f && effect == null) return
        try {
            if (effect == null || session != player.audioSessionId) {
                release()
                session = player.audioSessionId
                effect = LoudnessEnhancer(session)
            }
            effect?.setTargetGain(boostGain(level))
            effect?.enabled = level > 1f
        } catch (_: RuntimeException) {
            // Some phones have no such effect
            available = false
            level = 1f
            release()
        }
    }

    fun release() {
        try { effect?.release() } catch (_: RuntimeException) { }
        effect = null
    }
}

/** One entry of what plays now and next. */
data class QueueItem(val id: Long, val path: String, val title: String, val thumbnail: String?, val url: String, val audio: Boolean)

private fun Download.playable() = kind.isMedia && status == DownloadStatus.COMPLETED && !filePath.isNullOrEmpty()

private fun Download.toQueueItem() = QueueItem(id, filePath.orEmpty(), title, picture, url, isAudioOnly)

/** A list made by the user plays as it is, videos and music together. */
fun playList(items: List<Download>): List<QueueItem> = items.filter { it.playable() }.map { it.toQueueItem() }

/**
 * What plays around [currentId]: the rest of its playlist in order, or the other loose files of the same kind.
 * [visible] must not contain hidden downloads; a hidden one plays alone.
 */
fun playQueue(visible: List<Download>, currentId: Long): List<QueueItem> {
    val current = visible.firstOrNull { it.id == currentId } ?: return emptyList()
    val same = visible.filter {
        it.playable() && it.isAudioOnly == current.isAudioOnly && it.playlistId == current.playlistId
    }
    return (if (current.playlistId == null) same else same.sortedWith(compareBy({ it.createdAt }, { it.id })))
        .map { it.toQueueItem() }
}

/** The languages last picked, used again for the next videos. */
class PlayerChoices @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("player_choices", Context.MODE_PRIVATE)

    /** null: never chosen. Empty: the user turned subtitles off. */
    fun language(type: Int): String? = prefs.getString("language_$type", null)
    fun remember(type: Int, language: String?) = prefs.edit().putString("language_$type", language.orEmpty()).apply()

    /** The gain of each band; empty until the equalizer is used. */
    var equalizer: List<Int>
        get() = prefs.getString("equalizer", null)?.split(',')?.mapNotNull { it.toIntOrNull() }.orEmpty()
        set(value) = prefs.edit().putString("equalizer", value.joinToString(",")).apply()

    var subtitleSize: Float
        get() = prefs.getFloat("subtitle_size", 1f)
        set(value) = prefs.edit().putFloat("subtitle_size", value).apply()

    /** Whether a video goes on as sound when the screen is off or another app is in front. */
    var background: Boolean
        get() = prefs.getBoolean("background", false)
        set(value) = prefs.edit().putBoolean("background", value).apply()

    fun applyTo(player: Player) {
        val builder = player.trackSelectionParameters.buildUpon()
        language(C.TRACK_TYPE_AUDIO)?.takeIf { it.isNotEmpty() }?.let { builder.setPreferredAudioLanguage(it) }
        when (val text = language(C.TRACK_TYPE_TEXT)) {
            null -> Unit
            "" -> builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            else -> builder.setPreferredTextLanguage(text)
        }
        player.trackSelectionParameters = builder.build()
    }
}
