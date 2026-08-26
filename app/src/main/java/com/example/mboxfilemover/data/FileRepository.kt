package com.example.mboxfilemover.data

import android.content.Context
import android.net.Uri
import com.example.mboxfilemover.model.FileItem
import kotlinx.coroutines.flow.first

/**
 * Repository layer sitting between the ViewModel and the SAF/DataStore
 * layers. Keeps the ViewModel free of direct ContentResolver/DocumentFile
 * calls, per the architecture in task requirement #20.
 */
class FileRepository(context: Context) {

    private val safManager = SafManager(context)
    private val preferencesManager = PreferencesManager(context)
    val fileMoveManager = FileMoveManager(context)

    /**
     * Attempts to resolve a currently-valid Mbox source directory Uri, first
     * by checking DataStore for a previously saved Uri and then confirming
     * Android still honors that grant. Returns null if no valid grant
     * exists (a fresh pick via [mboxAccessIntent] is then required).
     */
    suspend fun getValidMboxUri(): Uri? {
        val saved = preferencesManager.mboxTreeUri.first()
        return safManager.getPersistedMboxUri(saved)
    }

    fun mboxAccessIntent() = safManager.requestMboxAccess()

    fun destinationPickerIntent() = safManager.requestDestination()

    suspend fun persistMboxUri(uri: Uri) {
        safManager.persistPermission(uri)
        preferencesManager.saveMboxTreeUri(uri.toString())
    }

    suspend fun persistDestinationUri(uri: Uri) {
        safManager.persistPermission(uri)
        preferencesManager.saveDestinationTreeUri(uri.toString())
    }

    suspend fun getSavedDestinationUri(): Uri? {
        val saved = preferencesManager.destinationTreeUri.first() ?: return null
        val uri = Uri.parse(saved)
        return if (safManager.hasValidPermission(uri)) uri else null
    }

    fun destinationDisplayName(uri: Uri): String = safManager.displayNameFor(uri)

    suspend fun listFiles(uri: Uri): List<FileItem> = safManager.listFiles(uri)

    fun hasValidPermission(uri: Uri): Boolean = safManager.hasValidPermission(uri)

    suspend fun clearMboxAccess() {
        val saved = preferencesManager.mboxTreeUri.first()
        if (saved != null) {
            safManager.releasePermission(Uri.parse(saved))
        }
        preferencesManager.clearMboxTreeUri()
    }
}
