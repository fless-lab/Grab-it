package com.raouf.grabit.data.downloader

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoQualitiesTest {

    private fun picture(width: Int, height: Int, codec: String = "avc1.64", bytes: Long? = null, sound: String = "none") =
        """{"width":$width,"height":$height,"vcodec":"$codec","acodec":"$sound","filesize":$bytes}"""

    private val sound = """{"vcodec":"none","acodec":"mp4a.40.2","filesize":7}"""

    private fun of(vararg formats: String, preferH264: Boolean = true) =
        qualitiesOf(JsonParser.parseString("""{"formats":[${formats.joinToString(",")}]}""").asJsonObject, 100, preferH264)
            .map { Triple(it.quality, it.formatId, it.filesize) }

    @Test
    fun aWideFilmHasItsUsualNames() = assertEquals(
        listOf(
            Triple("Best", "bv*+ba/b", 79L), Triple("1080p", "res:804", 79L), Triple("720p", "res:536", 30L),
            Triple("480p", "res:358", 20L), Triple("Audio MP3", "ba/b", 7L),
        ),
        of(
            sound, picture(854, 358, bytes = 13), picture(1280, 536, bytes = 23), picture(1920, 804, "vp9", 52), picture(1920, 804, bytes = 72),
            picture(2048, 858, "vp9", 120), picture(256, 108, bytes = 1),
        ),
    )

    @Test
    fun anUprightVideoToo() = assertEquals(
        listOf("Best" to "bv*+ba/b", "1080p" to "res:1080", "720p" to "res:720", "Audio MP3" to "ba/b"),
        of(sound, picture(1080, 1920), picture(720, 1280)).map { it.first to it.second },
    )

    @Test
    fun theSizeIsTheOneOfWhatWillBeTaken() {
        val formats = arrayOf(sound, picture(1920, 1080, "av01", 40), picture(1920, 1080, bytes = 70), picture(3840, 2160, "vp9", 300))
        assertEquals(77L, of(*formats).first().third)
        assertEquals(307L, of(*formats, preferH264 = false).first().third)
        assertEquals(listOf("Best", "4K", "1080p", "Audio MP3"), of(*formats).map { it.first })
    }

    @Test
    fun aRealSizeCountsMoreThanAGuess() {
        val guess = """{"width":1920,"height":1080,"vcodec":"avc1","acodec":"none","filesize_approx":195}"""
        assertEquals(77L, of(sound, guess, picture(1920, 1080, bytes = 70)).first().third)
        assertEquals(202L, of(sound, guess).first().third)
    }

    @Test
    fun aFileWithItsOwnSoundCountsItOnce() = assertEquals(50L, of(sound, picture(1280, 720, bytes = 50, sound = "mp4a")).first().third)

    @Test
    fun soundAloneOffersNoPicture() = assertEquals(listOf("Audio MP3"), of(sound).map { it.first })

    @Test
    fun aSiteThatSaysNothingStillHasChoices() = assertEquals(listOf("Best", "720p", "480p", "Audio MP3"), of().map { it.first })
}
