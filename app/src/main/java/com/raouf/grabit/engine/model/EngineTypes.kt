package com.raouf.grabit.engine.model

import com.raouf.grabit.data.db.DownloadEntity
import com.raouf.grabit.domain.model.VideoSource
import kotlinx.coroutines.flow.Flow

enum class WaitReason { NETWORK, WIFI, STORAGE, CHARGING, HOURS }

/** When downloads may run, in minutes of the day; past midnight when [from] comes after [until]. */
data class DownloadHours(val from: Int, val until: Int) {
    operator fun contains(minute: Int): Boolean = when {
        from == until -> true
        from < until -> minute in from until until
        else -> minute >= from || minute < until
    }
}

enum class ErrorKind {
    NETWORK, EXPIRED, BOT_CHECK, LOGIN_REQUIRED, GEO, UNSUPPORTED, NOT_FOUND,
    FORMAT_UNAVAILABLE, NO_SOURCES, TORRENTS_BLOCKED, STORAGE, ENGINE, UNKNOWN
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
    val isHidden: Boolean = false,
    val referer: String? = null,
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

interface PhoneState {
    fun isOnline(): Boolean
    fun isUnmetered(): Boolean
    fun isPluggedIn(): Boolean
    /** Emits when one of these changes. */
    val changes: Flow<Unit>
}

/** Told once per download that ends, successfully or not. */
fun interface DownloadOutcomes { suspend fun onFinished(item: DownloadEntity) }

interface EngineSettings {
    suspend fun maxConcurrent(): Int
    suspend fun wifiOnly(): Boolean
    suspend fun chargingOnly(): Boolean
    /** Null: at any time. */
    suspend fun hours(): DownloadHours?
    /** Bytes per second for each download, 0 for no limit. */
    suspend fun speedLimit(): Long
    suspend fun maxQuality(): Boolean
    suspend fun updateChannel(): String
    suspend fun lastEngineUpdate(): Long
    suspend fun setLastEngineUpdate(at: Long)
}
