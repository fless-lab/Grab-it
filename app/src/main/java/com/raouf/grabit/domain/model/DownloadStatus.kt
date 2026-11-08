package com.raouf.grabit.domain.model

enum class DownloadStatus {
    QUEUED,
    EXTRACTING,
    DOWNLOADING,
    POST_PROCESSING,
    FINALIZING,
    COMPLETED,
    PAUSED,
    WAITING,
    FAILED
}
