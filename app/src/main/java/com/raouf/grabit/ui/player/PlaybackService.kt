package com.raouf.grabit.ui.player

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.raouf.grabit.R

/**
 * Keeps the sound going, with its notification, while the player's screen is not in front. The screen owns the player:
 * this only tells Android that someone is listening, and goes away with the screen.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_pip_play) })
        running = this
        current?.let(::addSession) ?: stopSelf()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        private var current: MediaSession? = null
        private var running: PlaybackService? = null

        fun attach(context: Context, session: MediaSession) {
            current?.takeIf { it !== session }?.let { old -> running?.removeSession(old) }
            current = session
            running?.addSession(session) ?: try {
                context.startService(Intent(context, PlaybackService::class.java))
            } catch (e: IllegalStateException) {
                Log.w("PlaybackService", "Not allowed to start now", e)
            }
        }

        fun detach(session: MediaSession) {
            if (current !== session) return
            current = null
            running?.run {
                removeSession(session)
                stopSelf()
            }
        }
    }
}
