package com.raouf.grabit.domain.model

import com.raouf.grabit.str
import com.raouf.grabit.R

data class Download(
    val id: Long = 0,
    val url: String,
    val title: String,
    val thumbnail: String?,
    val source: VideoSource,
    val status: DownloadStatus,
    val progress: Float = 0f,
    val filePath: String? = null,
    val fileSize: Long? = null,
    val isAudioOnly: Boolean = false,
    val quality: String = "",
    val formatId: String = "best",
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val errorMessage: String? = null,
    val playlistId: String? = null,
    val playlistTitle: String? = null,
    val subLangs: String? = null,
    val isHidden: Boolean = false,
    val waitReason: String? = null,
    val errorKind: String? = null,
    val attempt: Int = 0,
    val downloadedBytes: Long = 0,
    val totalBytes: Long? = null,
    val workDir: String? = null,
    val cookiesPath: String? = null,
    val userAgent: String? = null,
    val nextRetryAt: Long? = null,
    val fileMissing: Boolean = false,
    /** The page a direct media address was found on; some sites refuse the address without it. */
    val referer: String? = null,
) {
    /** The site's own picture, or the file itself once it is here: a frame is then taken from it. */
    val picture: String? get() = thumbnail ?: filePath?.takeIf { !isAudioOnly && !fileMissing && status == DownloadStatus.COMPLETED }

    val siteName: String get() = if (source != VideoSource.OTHER) source.displayName else siteNameOf(url)
}

/** "https://www.arte.tv/fr/x" is "arte.tv". */
fun siteNameOf(url: String): String =
    url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':')
        .removePrefix("www.").removePrefix("m.").ifBlank { str(R.string.other_site) }
