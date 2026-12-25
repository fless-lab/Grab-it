package com.raouf.grabit.domain.model

import com.raouf.grabit.engine.direct.RemoteFile

enum class FileKind {
    VIDEO, AUDIO, IMAGE, ARCHIVE, APP, DOCUMENT, OTHER;

    /** Something for the player. */
    val isMedia get() = this == VIDEO || this == AUDIO

    companion object {
        private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "heic", "bmp", "svg")
        private val archives = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "xz", "bz2", "zst", "iso", "img")
        private val apps = setOf("apk", "apks", "xapk", "exe", "msi", "dmg", "deb", "rpm", "appimage")
        private val documents = setOf("pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "txt", "csv", "rtf", "md", "json", "xml")

        fun of(extension: String): FileKind = when (extension.lowercase()) {
            in RemoteFile.videoExtensions -> VIDEO
            in RemoteFile.audioExtensions -> AUDIO
            in images -> IMAGE
            in archives -> ARCHIVE
            in apps -> APP
            in documents -> DOCUMENT
            else -> OTHER
        }
    }
}
