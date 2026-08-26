package com.example.mboxfilemover.model

import android.net.Uri

/**
 * Represents a single file or directory as returned by the Storage Access
 * Framework (via DocumentFile). We deliberately keep a [Uri] here instead of
 * a filesystem path - SAF-backed content (like another app's Android/data
 * directory) has no accessible filesystem path from this app's perspective,
 * only a content:// Uri that the system resolves on our behalf.
 */
data class FileItem(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mimeType: String,
    val isDirectory: Boolean
)

/**
 * Which broad category a file belongs to, used to pick an icon and to give
 * the user a readable type indicator next to the file size.
 */
enum class FileCategory {
    VIDEO, IMAGE, AUDIO, PDF, ARCHIVE, DOCUMENT, DIRECTORY, GENERIC;

    companion object {
        fun fromMimeType(mimeType: String, isDirectory: Boolean): FileCategory {
            if (isDirectory) return DIRECTORY
            return when {
                mimeType.startsWith("video/") -> VIDEO
                mimeType.startsWith("image/") -> IMAGE
                mimeType.startsWith("audio/") -> AUDIO
                mimeType == "application/pdf" -> PDF
                mimeType in ARCHIVE_MIME_TYPES -> ARCHIVE
                mimeType in DOCUMENT_MIME_TYPES -> DOCUMENT
                else -> GENERIC
            }
        }

        private val ARCHIVE_MIME_TYPES = setOf(
            "application/zip",
            "application/x-rar-compressed",
            "application/x-7z-compressed",
            "application/x-tar",
            "application/gzip",
            "application/x-gzip"
        )

        private val DOCUMENT_MIME_TYPES = setOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "text/plain",
            "text/csv"
        )
    }
}
