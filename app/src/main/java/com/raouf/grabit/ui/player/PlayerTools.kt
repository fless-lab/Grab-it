package com.raouf.grabit.ui.player

import androidx.annotation.StringRes
import com.raouf.grabit.str
import com.raouf.grabit.R
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale
import kotlin.coroutines.resume

/** Ready-made settings; the gain in decibels for a frequency in hertz. */
enum class EqPreset(@StringRes val label: Int, val gain: (hz: Int) -> Int) {
    FLAT(R.string.off, { 0 }),
    BASS(R.string.bass, { if (it < 120) 7 else if (it < 400) 4 else 0 }),
    VOICES(R.string.voices, { if (it < 150) -5 else if (it in 700..5000) 5 else 0 }),
    BRIGHT(R.string.bright, { if (it > 8000) 6 else if (it > 2500) 4 else 0 }),
    NIGHT(R.string.night, { if (it < 200) -7 else if (it in 700..5000) 3 else 0 }),
}

class EqBand(val hz: Int, val gain: Int)

/** The phone's own equalizer, on this player's sound only. Gains are in hundredths of a decibel, as Android counts them. */
@OptIn(UnstableApi::class)
class SoundEqualizer(private val player: ExoPlayer, private val choices: PlayerChoices) : Player.Listener {

    var bands by mutableStateOf<List<EqBand>>(emptyList())
        private set
    var limit = 1500
        private set
    private var effect: Equalizer? = null

    val preset: EqPreset? get() = EqPreset.entries.find { preset -> bands.all { it.gain == clamp(preset.gain(it.hz) * 100) } }

    init {
        player.addListener(this)
        open()
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) = open()

    private fun open() {
        release()
        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        try {
            val eq = Equalizer(0, player.audioSessionId)
            effect = eq
            limit = eq.bandLevelRange[1].toInt()
            val saved = choices.equalizer
            bands = List(eq.numberOfBands.toInt()) { EqBand(eq.getCenterFreq(it.toShort()) / 1000, clamp(saved.getOrElse(it) { 0 })) }
            apply()
        } catch (_: RuntimeException) {
            // Some phones have no equalizer
            bands = emptyList()
            release()
        }
    }

    fun use(preset: EqPreset) = change(bands.map { EqBand(it.hz, clamp(preset.gain(it.hz) * 100)) })

    fun set(index: Int, gain: Int) = change(bands.mapIndexed { i, band -> if (i == index) EqBand(band.hz, clamp(gain)) else band })

    private fun change(to: List<EqBand>) {
        bands = to
        choices.equalizer = to.map { it.gain }
        apply()
    }

    private fun apply() {
        try {
            bands.forEachIndexed { index, band -> effect?.setBandLevel(index.toShort(), band.gain.toShort()) }
            effect?.enabled = bands.any { it.gain != 0 }
        } catch (_: RuntimeException) {
            // Another app took the effect: the sound goes on unchanged
        }
    }

    private fun clamp(gain: Int) = gain.coerceIn(-limit, limit)

    fun release() {
        try { effect?.release() } catch (_: RuntimeException) { }
        effect = null
    }
}

/** A subtitle file the user opened, kept so that its timing can be moved. */
class AddedSubtitles(val name: String, val text: String, val extension: String) {
    val mimeType get() = when (extension) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}

val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa")

/** Many subtitle files found online are not in UTF-8: accents would come out wrong. */
fun decodeSubtitles(bytes: ByteArray): String {
    fun starts(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
    if (starts(0xFF, 0xFE) || starts(0xFE, 0xFF)) return String(bytes, Charsets.UTF_16)
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }
}

private val stamp = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})([.,])(\d{2,3})""")

/** Moves every line later, or earlier with a negative [ms]. Words that look like a time are left alone. */
fun shiftSubtitles(text: String, ms: Long): String = if (ms == 0L) text else text.lineSequence().joinToString("\n") { line ->
    if ("-->" !in line && !line.startsWith("Dialogue:")) return@joinToString line
    var left = 2 // A line's start and end; anything after is what is said
    stamp.replace(line) { match ->
        if (left-- <= 0) return@replace match.value
        val (h, m, s, dot, part) = match.destructured
        val unit = if (part.length == 2) 10 else 1
        val at = ((h.ifEmpty { "0" }.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + part.toLong() * unit
        val to = (at + ms).coerceAtLeast(0)
        val hours = if (h.isEmpty() && to < 3_600_000) "" else String.format(Locale.ROOT, if (h.length == 1) "%d:" else "%02d:", to / 3_600_000)
        String.format(Locale.ROOT, "%s%02d:%02d%s%0${part.length}d", hours, to / 60_000 % 60, to / 1000 % 60, dot, to % 1000 / unit)
    }
}

/** Saves the picture on screen, without the controls, in Pictures/Grabit. False if it could not. */
suspend fun capture(context: Context, surface: SurfaceView, width: Int, height: Int, title: String, at: String): Boolean {
    if (width <= 0 || height <= 0) return false
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val copied = suspendCancellableCoroutine { waiting ->
        try {
            PixelCopy.request(surface, bitmap, { waiting.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            waiting.resume(false) // The surface is gone
        }
    }
    return copied && withContext(Dispatchers.IO) {
        val name = "${title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifEmpty { str(R.string.video) }} ${at.replace(':', '-')}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Grabit")
        }
        try {
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
            context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) } ?: false
        } catch (_: Exception) {
            false // No room left, or no permission on old phones
        }
    }
}
