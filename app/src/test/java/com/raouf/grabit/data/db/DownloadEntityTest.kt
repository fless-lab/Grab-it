package com.raouf.grabit.data.db

import com.raouf.grabit.domain.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadEntityTest {
    private fun entity(status: String) = DownloadEntity(
        url = "https://x", title = "t", thumbnail = null, source = "OTHER", status = status,
    )

    @Test
    fun unknownStatusMapsToFailed() {
        assertEquals(DownloadStatus.FAILED, entity("WAITING_NETWORK").toDomain().status)
    }

    @Test
    fun newStatusesMap() {
        assertEquals(DownloadStatus.WAITING, entity("WAITING").toDomain().status)
        assertEquals(DownloadStatus.FINALIZING, entity("FINALIZING").toDomain().status)
    }
}
