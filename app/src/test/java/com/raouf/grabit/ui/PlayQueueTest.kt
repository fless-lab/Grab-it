package com.raouf.grabit.ui

import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.ui.player.boostGain
import com.raouf.grabit.ui.player.playQueue
import com.raouf.grabit.ui.player.shuffledFrom
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayQueueTest {

    private fun item(id: Long, playlist: String? = null, audio: Boolean = false, status: DownloadStatus = DownloadStatus.COMPLETED) = Download(
        id = id, url = "u$id", title = "t$id", thumbnail = null, source = VideoSource.fromUrl("https://e.com"), status = status,
        filePath = if (status == DownloadStatus.COMPLETED) "/f$id" else null, playlistId = playlist, isAudioOnly = audio, createdAt = id,
    )

    @Test
    fun aPlaylistPlaysInItsOwnOrderAndLooseVideosTogether() {
        val all = listOf(item(7), item(6, "p"), item(5, "p"), item(4, audio = true), item(3, status = DownloadStatus.PAUSED), item(2, "p"), item(1))
        assertEquals(listOf(2L, 5L, 6L), playQueue(all, 5).map { it.id })
        assertEquals(listOf(7L, 1L), playQueue(all, 1).map { it.id })
        assertEquals(listOf(4L), playQueue(all, 4).map { it.id })
        assertEquals(emptyList<Long>(), playQueue(all, 99).map { it.id })
    }

    @Test
    fun aRandomOrderStartsFromTheOnePlayingAndForgetsNone() {
        repeat(50) {
            val order = shuffledFrom(4, 5).toList()
            assertEquals(4, order.first())
            assertEquals(listOf(0, 1, 2, 3, 4), order.sorted())
        }
        assertEquals(listOf(0, 1), shuffledFrom(-1, 2).sorted())
        assertEquals(emptyList<Int>(), shuffledFrom(0, 0).toList())
    }

    @Test
    fun boostStaysWithinItsLimits() {
        assertEquals(listOf(0, 0, 602, 954, 954), listOf(0.5f, 1f, 2f, 3f, 9f).map(::boostGain))
    }
}
