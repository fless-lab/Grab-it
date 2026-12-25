package com.raouf.grabit.ui.player

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UnreadableTest {
    private fun track(mime: String, support: Int) = Tracks.Group(
        TrackGroup(Format.Builder().setSampleMimeType(mime).build()), false, intArrayOf(support), booleanArrayOf(false),
    )

    private val picture = track(MimeTypes.VIDEO_H264, C.FORMAT_HANDLED)
    private val sound = track(MimeTypes.AUDIO_AAC, C.FORMAT_HANDLED)

    @Test
    fun aNormalFilmSaysNothing() {
        assertEquals(null, unreadable(Tracks(listOf(picture, sound))))
        assertEquals(null, unreadable(Tracks(listOf(picture))))
        assertEquals(null, unreadable(Tracks.EMPTY))
    }

    @Test
    fun anUnknownPictureOrSoundIsSaid() {
        val oldPicture = track(MimeTypes.VIDEO_MPEG2, C.FORMAT_UNSUPPORTED_SUBTYPE)
        val dts = track(MimeTypes.AUDIO_DTS, C.FORMAT_UNSUPPORTED_SUBTYPE)
        assertEquals(Unreadable.PICTURE, unreadable(Tracks(listOf(oldPicture, sound))))
        assertEquals(Unreadable.SOUND, unreadable(Tracks(listOf(picture, dts))))
        assertEquals(null, unreadable(Tracks(listOf(picture, dts, sound))))
    }

    @Test
    fun aPictureJustTooBigIsStillTried() {
        assertEquals(null, unreadable(Tracks(listOf(track(MimeTypes.VIDEO_H265, C.FORMAT_EXCEEDS_CAPABILITIES), sound))))
    }
}
