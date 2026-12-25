package com.raouf.grabit.ui.player

import android.media.AudioManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * During a call Android refuses the sound to every other app that asks for it, and the player would stay paused
 * whatever is pressed. It may still play, as long as it does not ask: so during a call it stops asking.
 */
internal class SoundHold(private val player: ExoPlayer, private val attributes: AudioAttributes, private val phone: AudioManager) : Player.Listener {
    private var asking = true
    private var wantedToPlay = player.playWhenReady

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // Taken away while playing is another app starting its own sound: that one keeps it
        val refused = !playWhenReady && !wantedToPlay && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
        wantedToPlay = playWhenReady
        if (refused && phone.mode != AudioManager.MODE_NORMAL) {
            ask(false)
            player.play()
        } else if (!player.playWhenReady && !asking) {
            // Really paused, not the pause passed through above: the next start asks again, in case the call is over
            ask(true)
        }
    }

    private fun ask(on: Boolean) {
        asking = on
        player.setAudioAttributes(attributes, on)
    }
}
