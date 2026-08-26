package com.example.mboxfilemover.model

import android.net.Uri

/**
 * Overall access state for the Mbox source directory. This exists so the UI
 * can distinguish "we haven't checked yet", "we have a working grant", and
 * "Android would not let us access this directory" - see AGENTS/requirement
 * #5 and #34: this app must never claim access it doesn't actually have.
 */
sealed class AccessState {
    data object Checking : AccessState()
    data object NotGranted : AccessState()
    data class Granted(val treeUri: Uri) : AccessState()
    data class Denied(val reason: String) : AccessState()
}

data class MboxUiState(
    val isLoading: Boolean = false,
    val accessState: AccessState = AccessState.Checking,
    val files: List<FileItem> = emptyList(),
    val selectedFiles: Set<Uri> = emptySet(),
    val currentDirectory: Uri? = null,
    val destinationUri: Uri? = null,
    val destinationDisplayName: String? = null,
    val isMoving: Boolean = false,
    val progress: Float = 0f,
    val currentFileName: String? = null,
    val currentFileIndex: Int = 0,
    val totalFilesToMove: Int = 0,
    val bytesMoved: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
    val infoMessage: String? = null,
    val showMoveConfirmation: Boolean = false,
    val lastMoveResult: MoveSummary? = null
)

data class MoveSummary(
    val succeeded: List<String>,
    val failed: List<Pair<String, String>> // name to failure reason
)
