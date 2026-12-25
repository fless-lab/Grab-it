package com.raouf.grabit.watch

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * The player as buttons, gestures and notifications see it: nobody can jump to what hasn't arrived. [limitMs] is null
 * when everything has.
 */
@OptIn(UnstableApi::class)
internal class WatchedPlayer(player: Player, private val limitMs: () -> Long?) : ForwardingPlayer(player) {

    override fun seekTo(positionMs: Long) = super.seekTo(within(positionMs))

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) =
        super.seekTo(mediaItemIndex, if (mediaItemIndex == currentMediaItemIndex) within(positionMs) else positionMs)

    override fun seekForward() = seekTo(currentPosition + seekForwardIncrement)

    override fun seekBack() = seekTo((currentPosition - seekBackIncrement).coerceAtLeast(0))

    /** Never backwards: a jump that isn't possible leaves the video where it is. */
    private fun within(positionMs: Long): Long =
        limitMs()?.let { positionMs.coerceAtMost(maxOf(it - MARGIN_MS, currentPosition)) } ?: positionMs

    private companion object {
        const val MARGIN_MS = 1_000L
    }
}
