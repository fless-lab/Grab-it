package com.raouf.grabit.ui.player

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SoundHoldTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phone = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).build()
    private val player = ExoPlayer.Builder(context).setAudioAttributes(attributes, true).build().apply {
        addListener(SoundHold(this, attributes, phone))
        setMediaItem(MediaItem.fromUri("file:///nothing.mp4"))
        prepare()
    }

    private fun refuseTheSound() = shadowOf(phone).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    @After
    fun stop() = player.release()

    @Test
    fun duringACallTheVideoPlaysAllTheSame() {
        phone.mode = AudioManager.MODE_IN_COMMUNICATION
        refuseTheSound()
        player.play()
        settle()
        assertTrue(player.playWhenReady)

        // And again after a pause
        player.pause()
        settle()
        refuseTheSound()
        player.play()
        settle()
        assertTrue(player.playWhenReady)
    }

    @Test
    fun withoutACallARefusalIsRespected() {
        refuseTheSound()
        player.play()
        settle()
        assertFalse(player.playWhenReady)
    }
}
