package com.example.mboxfilemover.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.mboxfilemover.model.AccessState
import com.example.mboxfilemover.model.MboxUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MboxScreen(
    uiState: MboxUiState,
    onRequestMboxAccess: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelection: (android.net.Uri) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onMoveClicked: () -> Unit,
    onConfirmMove: () -> Unit,
    onDismissMoveConfirmation: () -> Unit,
    onCancelMove: () -> Unit,
    onDismissError: () -> Unit,
    onDismissInfo: () -> Unit,
    onDismissMoveResult: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            onDismissError()
        }
    }
    LaunchedEffect(uiState.infoMessage) {
        uiState.infoMessage?.let {
            snackbarHostState.showSnackbar(it)
            onDismissInfo()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mbox File Mover", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (val access = uiState.accessState) {
                is AccessState.Checking -> LoadingState()
                is AccessState.NotGranted -> AccessRequestState(onRequestMboxAccess)
                is AccessState.Denied -> AccessDeniedState(access.reason, onRequestMboxAccess)
                is AccessState.Granted -> FileListContent(
                    uiState = uiState,
                    onToggleSelection = onToggleSelection,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection,
                    onMoveClicked = onMoveClicked
                )
            }

            if (uiState.isMoving) {
                MoveProgressOverlay(uiState = uiState, onCancel = onCancelMove)
            }
        }
    }

    if (uiState.showMoveConfirmation) {
        MoveConfirmationDialog(
            fileCount = uiState.selectedFiles.size,
            singleFileName = uiState.files.firstOrNull { it.uri == uiState.selectedFiles.firstOrNull() }?.name,
            destinationName = uiState.destinationDisplayName ?: "the selected folder",
            onConfirm = onConfirmMove,
            onDismiss = onDismissMoveConfirmation
        )
    }

    uiState.lastMoveResult?.let { summary ->
        MoveResultDialog(summary = summary, onDismiss = onDismissMoveResult)
    }
}

@Composable
private fun LoadingState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun AccessRequestState(onRequestAccess: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.FolderOff,
            contentDescription = null,
            modifier = Modifier.height(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Connect the Mbox folder",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "To manage files, grant access to Mbox / Download / d using " +
                "the Android system folder picker. Android may not allow every " +
                "folder to be selected - if it doesn't, you'll see a clear " +
                "explanation instead of a silent failure.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequestAccess) {
            Text("Grant Access")
        }
    }
}

@Composable
private fun AccessDeniedState(reason: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.FolderOff,
            contentDescription = null,
            modifier = Modifier.height(64.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Access not available",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Android does not currently grant this app access to the " +
                "requested Mbox directory through the available public APIs.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onRetry) {
            Text("Try Again")
        }
    }
}

@Composable
private fun FileListContent(
    uiState: MboxUiState,
    onToggleSelection: (android.net.Uri) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onMoveClicked: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "Mbox / Download / d",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        HorizontalDivider()

        Box(modifier = Modifier.weight(1f)) {
            when {
                uiState.isLoading -> LoadingState()
                uiState.files.isEmpty() -> EmptyFolderState()
                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(uiState.files, key = { it.uri.toString() }) { file ->
                        FileRow(
                            file = file,
                            selected = file.uri in uiState.selectedFiles,
                            onSelected = { onToggleSelection(file.uri) }
                        )
                    }
                }
            }
        }

        HorizontalDivider()
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "${uiState.selectedFiles.size} files selected",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onSelectAll, modifier = Modifier.weight(1f)) {
                    Text("Select All")
                }
                OutlinedButton(onClick = onClearSelection, modifier = Modifier.weight(1f)) {
                    Text("Clear")
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onMoveClicked,
                enabled = uiState.selectedFiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Move Selected")
            }
        }
    }
}

@Composable
private fun EmptyFolderState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = "This folder is empty.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MoveProgressOverlay(uiState: MboxUiState, onCancel: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(32.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val title = if (uiState.totalFilesToMove > 1) {
                "Moving ${uiState.totalFilesToMove} files"
            } else {
                "Moving file..."
            }
            Text(title, style = MaterialTheme.typography.titleLarge)

            if (uiState.totalFilesToMove > 1) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "File ${uiState.currentFileIndex} of ${uiState.totalFilesToMove}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                uiState.currentFileName ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { uiState.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text("${(uiState.progress * 100).toInt()}%")
            Text(
                "${formatFileSize(uiState.bytesMoved)} / ${formatFileSize(uiState.totalBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onCancel) {
                Text("Cancel")
            }
        }
    }
}

@Composable
private fun MoveConfirmationDialog(
    fileCount: Int,
    singleFileName: String?,
    destinationName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (fileCount == 1 && singleFileName != null) "Move $singleFileName?"
                else "Move $fileCount files?"
            )
        },
        text = {
            Column {
                Text("Destination:")
                Text(destinationName, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Text("The original files will be removed after successful copying.")
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Move") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun MoveResultDialog(
    summary: com.example.mboxfilemover.model.MoveSummary,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (summary.failed.isEmpty()) {
                    "${summary.succeeded.size} files moved successfully"
                } else {
                    "Move finished with issues"
                }
            )
        },
        text = {
            Column {
                if (summary.succeeded.isNotEmpty()) {
                    Text("Moved:", fontWeight = FontWeight.Medium)
                    summary.succeeded.forEach { Text("• $it") }
                }
                if (summary.failed.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Failed:", fontWeight = FontWeight.Medium)
                    summary.failed.forEach { (name, reason) ->
                        Text("• $name — $reason")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    )
}
