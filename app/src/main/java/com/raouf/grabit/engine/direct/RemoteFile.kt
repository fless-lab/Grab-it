package com.raouf.grabit.engine.direct

import java.net.URI
import java.net.URLDecoder

/** What a server says about a file. */
data class RemoteFile(
    /** After the redirections. */
    val url: String,
    /** With its extension. */
    val name: String,
    val type: String?,
    val bytes: Long?,
    /** The server can send any part of it. */
    val inParts: Boolean,
    /** Changes with the content. */
    val version: String?,
    /** For the whole file, as the algorithm's Java name and the value in lower-case hexadecimal. */
    val checksum: Pair<String, String>? = null,
) {
    val extension get() = name.substringAfterLast('.', "").lowercase()
    val title get() = name.substringBeforeLast('.')
    val isVideo get() = type.orEmpty().startsWith("video/") || extension in videoExtensions
    val isAudio get() = !isVideo && (type.orEmpty().startsWith("audio/") || extension in audioExtensions)

    companion object {
        val videoExtensions = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "m2ts", "mpg", "mpeg", "flv", "wmv", "3gp", "ogv")
        val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "aiff")

        fun isMedia(extension: String) = extension.lowercase().let { it in videoExtensions || it in audioExtensions }

        /** Pages, and lists of pieces that only a media tool can put together. */
        private val notFiles = setOf(
            "text/html", "application/xhtml+xml", "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl",
            "application/dash+xml", "application/vnd.ms-sstr+xml", "application/f4m+xml",
        )
        private val programs = setOf("php", "asp", "aspx", "jsp", "cgi", "do")
        private val listExtensions = setOf("m3u8", "mpd", "ism", "f4m")

        /** Null when the address leads to a page or to a stream made of pieces. */
        fun from(asked: String, url: String, code: Int, header: (String) -> String?): RemoteFile? {
            val type = header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            val disposition = header("Content-Disposition")
            val attached = disposition?.trim()?.startsWith("attachment", ignoreCase = true) == true
            if (!attached && type in notFiles) return null
            val name = named(disposition) ?: pathName(url)?.takeIf { '.' in it } ?: pathName(asked) ?: pathName(url) ?: "file"
            val known = extensionOf(type)
            val full = when {
                !hasExtension(name) -> known?.let { "$name.$it" } ?: name
                // "download.php" is the program that sent the file
                name.substringAfterLast('.').lowercase() in programs -> "${name.substringBeforeLast('.')}.${known ?: "bin"}"
                else -> name
            }
            if (full.substringAfterLast('.', "").lowercase() in listExtensions) return null
            val range = header("Content-Range")
            val parts = code == 206 && range != null
            return RemoteFile(
                url = url, name = full, type = type,
                bytes = if (parts) range!!.substringAfterLast('/').trim().toLongOrNull() else header("Content-Length")?.trim()?.toLongOrNull(),
                inParts = parts && range!!.substringAfterLast('/').trim().toLongOrNull() != null,
                // A weak tag may stay the same when some bytes change
                version = header("ETag")?.takeIf { !it.startsWith("W/") } ?: header("Last-Modified"),
                checksum = checksum(header),
            )
        }

        private fun hasExtension(name: String): Boolean =
            name.substringAfterLast('.', "").let { it.length in 1..8 && it.all { c -> c.isLetterOrDigit() } && !it.all { c -> c.isDigit() } || it == "7z" }

        /** The name in a Content-Disposition header. The form with an encoding is the reliable one. */
        internal fun named(disposition: String?): String? {
            if (disposition == null) return null
            val encoded = Regex("""filename\*\s*=\s*([\w-]*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(disposition)?.let { match ->
                try {
                    URLDecoder.decode(match.groupValues[2].trim().trim('"').replace("+", "%2B"), match.groupValues[1].ifEmpty { "UTF-8" })
                } catch (_: Exception) {
                    null // An unknown encoding or a broken escape
                }
            }
            val plain = Regex("""filename\s*=\s*("((?:\\.|[^"\\])*)"|[^;]+)""", RegexOption.IGNORE_CASE).find(disposition)?.let { match ->
                val value = match.groupValues[2].ifEmpty { match.groupValues[1].trim().trim('"') }.replace(Regex("""\\(.)"""), "$1")
                // Many servers send UTF-8 where only Latin letters are allowed
                val repaired = String(value.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                if (value.all { it.code < 256 } && '\uFFFD' !in repaired) repaired else value
            }
            return clean(encoded ?: plain)
        }

        private fun pathName(url: String): String? {
            val path = try {
                URI(url).rawPath
            } catch (_: Exception) {
                url.substringBefore('?').substringBefore('#').substringAfter("://").substringAfter('/', "")
            }.orEmpty()
            val last = path.trimEnd('/').substringAfterLast('/')
            return clean(
                try {
                    URLDecoder.decode(last.replace("+", "%2B"), "UTF-8")
                } catch (_: IllegalArgumentException) {
                    last
                },
            )
        }

        // A server must not choose a folder
        private fun clean(name: String?): String? =
            name?.substringAfterLast('/')?.substringAfterLast('\\')?.trim()?.trimStart('.')?.takeIf { it.isNotEmpty() }

        private fun extensionOf(type: String?): String? = when (type) {
            null, "application/octet-stream", "binary/octet-stream", "application/force-download" -> null
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-matroska" -> "mkv"
            "video/mp2t" -> "ts"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/ogg" -> "ogg"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/wav", "audio/x-wav" -> "wav"
            "application/zip", "application/x-zip-compressed" -> "zip"
            "application/vnd.android.package-archive" -> "apk"
            "application/x-7z-compressed" -> "7z"
            "application/vnd.rar", "application/x-rar-compressed" -> "rar"
            "application/pdf" -> "pdf"
            "application/epub+zip" -> "epub"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "text/plain" -> "txt"
            "application/json" -> "json"
            else -> null
        }

        private fun checksum(header: (String) -> String?): Pair<String, String>? {
            val digests = listOfNotNull(header("Repr-Digest"), header("Digest"), header("x-goog-hash")).joinToString(",")
            fun find(name: String) = Regex("""(?:^|,)\s*$name=:?([A-Za-z0-9+/=]+)""", RegexOption.IGNORE_CASE).find(digests)?.groupValues?.get(1)
            find("sha-256")?.let { hex(it, 32) }?.let { return "SHA-256" to it }
            // Content-MD5 is left out: it covers the part that was asked for, not the file
            find("md5")?.let { hex(it, 16) }?.let { return "MD5" to it }
            return null
        }

        private fun hex(base64: String, size: Int): String? = try {
            java.util.Base64.getDecoder().decode(base64).takeIf { it.size == size }?.joinToString("") { "%02x".format(it) }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
