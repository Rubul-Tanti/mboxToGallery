package com.example.mboxfilemover

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.mboxfilemover.data.FileRepository
import com.example.mboxfilemover.data.SafAccessException
import com.example.mboxfilemover.model.AccessState
import com.example.mboxfilemover.model.MboxUiState
import com.example.mboxfilemover.model.MoveSummary
import com.example.mboxfilemover.worker.MoveFilesWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * All file-operation logic lives here (and below, in the repository/SAF
 * layers) rather than in Composables, per task requirement #19.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = FileRepository(application)
    private val workManager = WorkManager.getInstance(application)

    private val _uiState = MutableStateFlow(MboxUiState())
    val uiState: StateFlow<MboxUiState> = _uiState.asStateFlow()

    private var activeWorkId: UUID? = null

    init {
        checkExistingAccess()
    }

    // ---------------------------------------------------------------
    // First-run / startup access flow (task requirement #33)
    // ---------------------------------------------------------------

    fun checkExistingAccess() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(accessState = AccessState.Checking, isLoading = true)
            val existingUri = repository.getValidMboxUri()
            if (existingUri != null) {
                onMboxAccessGranted(existingUri, showToast = false)
            } else {
                _uiState.value = _uiState.value.copy(
                    accessState = AccessState.NotGranted,
                    isLoading = false
                )
            }
        }
    }

    /** Returns the intent to launch for requesting Mbox directory access. */
    fun mboxAccessIntent() = repository.mboxAccessIntent()

    /** Returns the intent to launch for picking a destination folder. */
    fun destinationPickerIntent() = repository.destinationPickerIntent()

    /**
     * Called from MainActivity's ActivityResult callback after the user
     * responds to the ACTION_OPEN_DOCUMENT_TREE picker for the Mbox source.
     */
    fun onMboxTreePicked(uri: Uri?) {
        if (uri == null) {
            // User cancelled/denied - do not repeatedly re-prompt (req #33).
            _uiState.value = _uiState.value.copy(
                accessState = AccessState.NotGranted,
                isLoading = false,
                infoMessage = "Access was not granted. You can try again anytime."
            )
            return
        }
        viewModelScope.launch {
            try {
                repository.persistMboxUri(uri)
                onMboxAccessGranted(uri, showToast = true)
            } catch (e: SecurityException) {
                _uiState.value = _uiState.value.copy(
                    accessState = AccessState.Denied(
                        "Android did not grant access to this directory."
                    ),
                    isLoading = false
                )
            }
        }
    }

    private suspend fun onMboxAccessGranted(uri: Uri, showToast: Boolean) {
        _uiState.value = _uiState.value.copy(
            accessState = AccessState.Granted(uri),
            currentDirectory = uri,
            isLoading = true,
            infoMessage = if (showToast) "Mbox folder connected." else null
        )
        refreshFiles()

        // Also restore a previously chosen destination, if any, so the user
        // doesn't have to re-pick it every session.
        val savedDestination = repository.getSavedDestinationUri()
        if (savedDestination != null) {
            _uiState.value = _uiState.value.copy(
                destinationUri = savedDestination,
                destinationDisplayName = repository.destinationDisplayName(savedDestination)
            )
        }
    }

    fun refreshFiles() {
        val treeUri = _uiState.value.currentDirectory ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val files = repository.listFiles(treeUri)
                _uiState.value = _uiState.value.copy(
                    files = files,
                    isLoading = false,
                    // Drop selections for files that no longer exist.
                    selectedFiles = _uiState.value.selectedFiles.intersect(
                        files.map { it.uri }.toSet()
                    )
                )
            } catch (e: SafAccessException) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "The Mbox Download/d folder could not be found."
                )
            } catch (e: SecurityException) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    accessState = AccessState.Denied("Unable to access the Mbox folder. Android did not grant access to this directory."),
                    error = "Unable to access the Mbox folder. Android did not grant access to this directory."
                )
            }
        }
    }

    // ---------------------------------------------------------------
    // Selection
    // ---------------------------------------------------------------

    fun toggleSelection(uri: Uri) {
        val current = _uiState.value.selectedFiles
        val updated = if (uri in current) current - uri else current + uri
        _uiState.value = _uiState.value.copy(selectedFiles = updated)
    }

    fun selectAll() {
        _uiState.value = _uiState.value.copy(
            selectedFiles = _uiState.value.files.filterNot { it.isDirectory }
                .map { it.uri }.toSet()
        )
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedFiles = emptySet())
    }

    // ---------------------------------------------------------------
    // Destination selection (task requirement #12)
    // ---------------------------------------------------------------

    fun onDestinationPicked(uri: Uri?) {
        if (uri == null) {
            _uiState.value = _uiState.value.copy(
                infoMessage = "No destination was selected."
            )
            return
        }
        viewModelScope.launch {
            repository.persistDestinationUri(uri)
            _uiState.value = _uiState.value.copy(
                destinationUri = uri,
                destinationDisplayName = repository.destinationDisplayName(uri),
                showMoveConfirmation = true
            )
        }
    }

    fun requestMoveConfirmation() {
        if (_uiState.value.selectedFiles.isEmpty()) return
        val destination = _uiState.value.destinationUri
        if (destination == null) {
            // No destination chosen yet this session - the caller (UI) is
            // expected to launch the destination picker; once picked,
            // onDestinationPicked() will show the confirmation dialog.
            return
        }
        _uiState.value = _uiState.value.copy(showMoveConfirmation = true)
    }

    fun dismissMoveConfirmation() {
        _uiState.value = _uiState.value.copy(showMoveConfirmation = false)
    }

    // ---------------------------------------------------------------
    // Moving files (task requirements #13-#18)
    // ---------------------------------------------------------------

    fun confirmMove() {
        val state = _uiState.value
        val destination = state.destinationUri ?: return
        val filesToMove = state.files.filter { it.uri in state.selectedFiles && !it.isDirectory }
        if (filesToMove.isEmpty()) return

        _uiState.value = state.copy(
            showMoveConfirmation = false,
            isMoving = true,
            progress = 0f,
            totalFilesToMove = filesToMove.size,
            currentFileIndex = 0,
            error = null,
            lastMoveResult = null
        )

        val inputData = Data.Builder()
            .putStringArray(
                MoveFilesWorker.KEY_SOURCE_URIS,
                filesToMove.map { it.uri.toString() }.toTypedArray()
            )
            .putStringArray(
                MoveFilesWorker.KEY_SOURCE_NAMES,
                filesToMove.map { it.name }.toTypedArray()
            )
            .putStringArray(
                MoveFilesWorker.KEY_SOURCE_MIME_TYPES,
                filesToMove.map { it.mimeType }.toTypedArray()
            )
            .putLongArray(
                MoveFilesWorker.KEY_SOURCE_SIZES,
                filesToMove.map { it.size }.toLongArray()
            )
            .putString(MoveFilesWorker.KEY_DESTINATION_URI, destination.toString())
            .build()

        val request = OneTimeWorkRequestBuilder<MoveFilesWorker>()
            .setInputData(inputData)
            .build()

        activeWorkId = request.id
        workManager.enqueue(request)
        observeWork(request.id)
    }

    private fun observeWork(workId: UUID) {
        viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(workId).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.RUNNING -> applyProgress(info.progress)
                    WorkInfo.State.SUCCEEDED -> applyResult(info.outputData, cancelled = false)
                    WorkInfo.State.FAILED -> applyResult(info.outputData, cancelled = false)
                    WorkInfo.State.CANCELLED -> applyResult(Data.EMPTY, cancelled = true)
                    else -> Unit
                }
            }
        }
    }

    private fun applyProgress(progress: Data) {
        val fraction = progress.getFloat(MoveFilesWorker.KEY_PROGRESS_FRACTION, 0f)
        val fileName = progress.getString(MoveFilesWorker.KEY_PROGRESS_FILE_NAME)
        val fileIndex = progress.getInt(MoveFilesWorker.KEY_PROGRESS_FILE_INDEX, 0)
        val fileTotal = progress.getInt(MoveFilesWorker.KEY_PROGRESS_FILE_TOTAL, 0)
        val bytesMoved = progress.getLong(MoveFilesWorker.KEY_PROGRESS_BYTES_MOVED, 0L)
        val totalBytes = progress.getLong(MoveFilesWorker.KEY_PROGRESS_TOTAL_BYTES, 0L)

        _uiState.value = _uiState.value.copy(
            progress = fraction,
            currentFileName = fileName,
            currentFileIndex = fileIndex,
            totalFilesToMove = if (fileTotal > 0) fileTotal else _uiState.value.totalFilesToMove,
            bytesMoved = bytesMoved,
            totalBytes = totalBytes
        )
    }

    private fun applyResult(outputData: Data, cancelled: Boolean) {
        val succeeded = outputData.getStringArray(MoveFilesWorker.KEY_RESULT_SUCCEEDED_NAMES)
            ?.toList() ?: emptyList()
        val failedNames = outputData.getStringArray(MoveFilesWorker.KEY_RESULT_FAILED_NAMES)
            ?.toList() ?: emptyList()
        val failedReasons = outputData.getStringArray(MoveFilesWorker.KEY_RESULT_FAILED_REASONS)
            ?.toList() ?: emptyList()
        val failed = failedNames.zip(failedReasons)

        _uiState.value = _uiState.value.copy(
            isMoving = false,
            progress = 0f,
            selectedFiles = emptySet(),
            lastMoveResult = if (cancelled && succeeded.isEmpty() && failed.isEmpty()) {
                null
            } else {
                MoveSummary(succeeded = succeeded, failed = failed)
            },
            infoMessage = if (cancelled) "Move cancelled." else null
        )
        activeWorkId = null
        refreshFiles()
    }

    fun cancelMove() {
        activeWorkId?.let { workManager.cancelWorkById(it) }
    }

    // ---------------------------------------------------------------
    // Message dismissal
    // ---------------------------------------------------------------

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearInfoMessage() {
        _uiState.value = _uiState.value.copy(infoMessage = null)
    }

    fun clearMoveResult() {
        _uiState.value = _uiState.value.copy(lastMoveResult = null)
    }
}
