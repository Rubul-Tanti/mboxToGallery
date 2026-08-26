package com.example.mboxfilemover

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.mboxfilemover.ui.MboxScreen
import com.example.mboxfilemover.ui.theme.MboxFileMoverTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    // Launches the SAF picker to request access to the Mbox source
    // directory. Persistable read/write flags are requested inside
    // SafManager.requestMboxAccess()'s Intent.
    private val mboxTreePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
        viewModel.onMboxTreePicked(uri)
    }

    // Launches the SAF picker to let the user choose a destination folder
    // (e.g. Download, Documents) that lives outside Android/data.
    private val destinationPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
        viewModel.onDestinationPicked(uri)
    }

    // Android 13+ requires runtime permission to post notifications, used
    // only for the WorkManager move-progress notification. The app still
    // works without it - notifications are best-effort, not required.
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op: move still proceeds regardless of the user's choice */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MboxFileMoverTheme {
                val uiState by viewModel.uiState.collectAsState()

                MboxScreen(
                    uiState = uiState,
                    onRequestMboxAccess = {
                        mboxTreePicker.launch(viewModel.mboxAccessIntent())
                    },
                    onRefresh = { viewModel.refreshFiles() },
                    onToggleSelection = { uri -> viewModel.toggleSelection(uri) },
                    onSelectAll = { viewModel.selectAll() },
                    onClearSelection = { viewModel.clearSelection() },
                    onMoveClicked = {
                        if (uiState.destinationUri != null) {
                            viewModel.requestMoveConfirmation()
                        } else {
                            destinationPicker.launch(viewModel.destinationPickerIntent())
                        }
                    },
                    onConfirmMove = { viewModel.confirmMove() },
                    onDismissMoveConfirmation = { viewModel.dismissMoveConfirmation() },
                    onCancelMove = { viewModel.cancelMove() },
                    onDismissError = { viewModel.clearError() },
                    onDismissInfo = { viewModel.clearInfoMessage() },
                    onDismissMoveResult = { viewModel.clearMoveResult() }
                )
            }
        }
    }
}
