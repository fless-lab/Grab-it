package com.raouf.grabit.engine.model

import com.raouf.grabit.domain.model.VideoSource

enum class WaitReason { NETWORK, WIFI, STORAGE }

enum class ErrorKind {
    NETWORK, EXPIRED, BOT_CHECK, LOGIN_REQUIRED, GEO, UNSUPPORTED,
    FORMAT_UNAVAILABLE, STORAGE, ENGINE, UNKNOWN
}

sealed interface RetryDecision {
    data class RetryAfter(val delayMs: Long, val fallbackFormat: String? = null) : RetryDecision
    data object RetryAfterEngineUpdate : RetryDecision
    data class WaitFor(val reason: WaitReason) : RetryDecision
    data object Fail : RetryDecision
}

data class NewDownload(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val source: VideoSource,
    val formatId: String,
    val quality: String,
    val isAudioOnly: Boolean,
    val subLangs: String? = null,
    val playlistId: String? = null,
    val playlistTitle: String? = null,
    val cookiesPath: String? = null,
    val userAgent: String? = null,
)

data class LiveProgress(
    val id: Long,
    val fraction: Float,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val speedBytesPerSec: Long?,
    val etaSeconds: Long?,
)

enum class DrainResult { IDLE, WAITING_CONSTRAINT, STOPPED }

fun interface Clock { fun now(): Long }

fun interface FreeSpace { fun bytes(): Long }

fun interface JsRuntimeProvider { fun arg(): String? }

interface ConnectivityChecker {
    fun isOnline(): Boolean
    fun isUnmetered(): Boolean
}

interface EngineSettings {
    suspend fun maxConcurrent(): Int
    suspend fun wifiOnly(): Boolean
    suspend fun maxQuality(): Boolean
    suspend fun updateChannel(): String
    suspend fun lastEngineUpdate(): Long
    suspend fun setLastEngineUpdate(at: Long)
}
