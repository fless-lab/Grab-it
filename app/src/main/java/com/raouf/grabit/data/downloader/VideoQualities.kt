package com.raouf.grabit.data.downloader

import com.google.gson.JsonObject
import com.raouf.grabit.domain.model.VideoFormat
import com.raouf.grabit.engine.Formats
import kotlin.math.abs
import kotlin.math.ln

/** [exact]: the site gave the size, nothing had to be guessed. */
private class Size(val bytes: Long, val exact: Boolean)

private class Picture(val shortSide: Int, val standard: Int, val h264: Boolean, val size: Size?)

private val standards = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)

/**
 * What can be asked for, from what the site offers. A wide film of 1920 x 804 is "1080p" to everyone, and so is an
 * upright video of 1080 x 1920: names go by the frame each one fits in, limits by the short side.
 */
internal fun qualitiesOf(video: JsonObject, seconds: Long?, preferH264: Boolean): List<VideoFormat> {
    val formats = video.get("formats")?.takeIf { it.isJsonArray }?.asJsonArray?.filter { it.isJsonObject }?.map { it.asJsonObject }.orEmpty()
    fun JsonObject.text(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString
    fun JsonObject.number(key: String) = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
    fun JsonObject.weight() = number("filesize")?.let { Size(it.toLong(), true) }
        ?: (number("filesize_approx") ?: number("tbr")?.takeIf { seconds != null && seconds > 0 }?.let { it * 1000 / 8 * seconds!! })?.let { Size(it.toLong(), false) }
    fun JsonObject.carries(codec: String) = text(codec).let { it != null && it != "none" }

    val sound = formats.filter { !it.carries("vcodec") && it.carries("acodec") }.mapNotNull { it.weight() }.let { sizes -> sizes.filter { it.exact }.ifEmpty { sizes } }.maxOfOrNull { it.bytes }
    val pictures = formats.filter { it.carries("vcodec") }.mapNotNull { format ->
        val height = format.number("height")?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
        val width = format.number("width")?.toInt()?.takeIf { it > 0 } ?: (height * 16 / 9)
        val short = minOf(width, height)
        val lines = maxOf(short, maxOf(width, height) * 9 / 16)
        val size = format.weight()?.let { if (format.carries("acodec")) it else Size(it.bytes + (sound ?: 0), it.exact) }
        Picture(short, standards.minBy { abs(ln(it.toDouble() / lines)) }, format.text("vcodec").orEmpty().startsWith("avc"), size)
    }
    /** The sharpest ones, among those every device plays when that is what counts. */
    fun List<Picture>.sharpest(): List<Picture> {
        val usual = filter { it.h264 }.takeIf { preferH264 && it.isNotEmpty() } ?: this
        return usual.filter { picture -> picture.shortSide == usual.maxOf { it.shortSide } }
    }
    // Streams in pieces only have a guess, often far too high
    fun List<Picture>.bytes() = mapNotNull { it.size }.let { sizes -> sizes.firstOrNull { it.exact } ?: sizes.firstOrNull() }?.bytes

    if (pictures.isEmpty() && formats.none { it.carries("acodec") }) return listOf(
        VideoFormat(Formats.COMPAT_DEFAULT, "mp4", Formats.BEST, null, false),
        VideoFormat(Formats.upTo(720), "mp4", "720p", null, false),
        VideoFormat(Formats.upTo(480), "mp4", "480p", null, false),
        VideoFormat(Formats.AUDIO, "mp3", Formats.MP3, null, true),
    )
    return buildList {
        if (pictures.isNotEmpty() || formats.any { it.carries("vcodec") }) add(VideoFormat(Formats.COMPAT_DEFAULT, "mp4", Formats.BEST, pictures.sharpest().bytes(), false))
        pictures.groupBy { it.standard }.toSortedMap(reverseOrder()).forEach { (standard, group) ->
            if (standard < 240) return@forEach
            val best = group.sharpest()
            add(VideoFormat(Formats.upTo(best.first().shortSide), "mp4", if (standard == 2160) "4K" else "${standard}p", best.bytes(), false))
        }
        add(VideoFormat(Formats.AUDIO, "mp3", Formats.MP3, sound, true))
    }
}
