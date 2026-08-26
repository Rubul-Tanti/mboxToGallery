package com.example.mboxfilemover.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.mboxfilemover.model.FileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SafManager centralizes all Storage Access Framework logic:
 *  - checking / requesting persisted permissions
 *  - launching the SAF directory picker
 *  - listing files via DocumentFile (never via java.io.File / raw paths)
 *
 * Nothing in this class ever converts a content:// Uri into a filesystem
 * path, and nothing in this class attempts to read Android/data via any
 * route other than a Uri that the user explicitly granted through
 * ACTION_OPEN_DOCUMENT_TREE.
 *
 * IMPORTANT REALITY CHECK (see task requirement #5 / #34):
 * Starting with Android 11, the system-provided SAF folder picker blocks the
 * user from picking most subdirectories under Android/data (including other
 * apps' private directories) - the "Save" button in the picker is disabled
 * for those folders on stock Android. Whether
 * Android/data/com.community.mbox.in/files/Download/d can actually be
 * selected depends on the OEM, Android version, and OS build. This class
 * does not - and cannot - make that directory selectable if the OS itself
 * refuses to allow it; it only uses the legitimate, documented API and
 * reports back whatever Android actually permits.
 */
class SafManager(private val context: Context) {

    companion object {
        // Human-readable path fragment, used only for display and for
        // building the initial-directory hint we pass to the picker via
        // DocumentsContract.EXTRA_INITIAL_URI. This is NOT a filesystem path
        // and is never opened directly with java.io.File.
        const val MBOX_PACKAGE = "com.community.mbox.in"
        const val MBOX_RELATIVE_PATH = "Android/data/$MBOX_PACKAGE/files/Download/d"

        private val PERSISTABLE_FLAGS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }

    /**
     * Returns the previously persisted tree Uri for the Mbox directory, if
     * Android still honors that grant, or null if no valid grant exists.
     */
    fun getPersistedMboxUri(savedUriString: String?): Uri? {
        if (savedUriString.isNullOrBlank()) return null
        val uri = Uri.parse(savedUriString)
        return if (hasValidPermission(uri)) uri else null
    }

    /**
     * Builds the ACTION_OPEN_DOCUMENT_TREE intent used to request access to
     * the Mbox directory. We supply EXTRA_INITIAL_URI as a hint so that, on
     * devices/OS versions that support it, the system picker opens closer to
     * the target folder. This is only a UX hint - Android decides on its own
     * whether the folder can actually be selected.
     */
    fun requestMboxAccess(): Intent = buildOpenTreeIntent(hintPath = MBOX_RELATIVE_PATH)

    /**
     * Builds the intent used to let the user pick a destination folder
     * (e.g. Download, Documents, Movies, Pictures) that lives outside the
     * restricted Android/data tree.
     */
    fun requestDestination(): Intent = buildOpenTreeIntent(hintPath = null)

    private fun buildOpenTreeIntent(hintPath: String?): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(PERSISTABLE_FLAGS)
            if (hintPath != null) {
                // Best-effort hint only; ignored by the system picker on
                // devices/paths where it isn't supported or isn't permitted.
                val initialUri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:$hintPath"
                )
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
            }
        }
    }

    /**
     * Persists a long-lived, reboot-surviving permission grant for [uri] so
     * the app does not need to prompt the user again on every launch.
     */
    fun persistPermission(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(uri, PERSISTABLE_FLAGS)
    }

    /**
     * Checks whether we currently hold a valid, non-expired persisted
     * permission for [uri] by inspecting contentResolver.persistedUriPermissions
     * rather than assuming the grant is still valid.
     */
    fun hasValidPermission(uri: Uri): Boolean {
        val persisted = context.contentResolver.persistedUriPermissions
        val match = persisted.firstOrNull { it.uri == uri }
            ?: return false
        if (!match.isReadPermission || !match.isWritePermission) return false

        // A permission can be present in the list but the underlying
        // directory may since have been deleted, renamed, or revoked by the
        // OS (e.g. the other app was uninstalled, or storage was
        // reformatted). Confirm the tree still actually resolves.
        return try {
            val doc = DocumentFile.fromTreeUri(context, uri)
            doc != null && doc.exists() && doc.isDirectory
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Releases a persisted permission grant, e.g. if the user wants to
     * disconnect a previously granted directory.
     */
    fun releasePermission(uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, PERSISTABLE_FLAGS)
        } catch (_: SecurityException) {
            // Already released or never held - nothing to do.
        }
    }

    /**
     * Lists the immediate children of the tree at [uri] using DocumentFile,
     * mapping each into a plain [FileItem]. Runs on Dispatchers.IO because
     * SAF/ContentResolver calls can block on disk or binder IPC.
     */
    suspend fun listFiles(uri: Uri): List<FileItem> = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, uri)
            ?: throw SafAccessException("The Mbox Download/d folder could not be found.")

        if (!root.exists() || !root.isDirectory) {
            throw SafAccessException("The Mbox Download/d folder could not be found.")
        }

        root.listFiles()
            .filter { it.name != null }
            .map { doc ->
                FileItem(
                    uri = doc.uri,
                    name = doc.name.orEmpty(),
                    size = doc.length(),
                    mimeType = doc.type ?: "application/octet-stream",
                    isDirectory = doc.isDirectory
                )
            }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /** Resolves a display name for a picked destination tree Uri. */
    fun displayNameFor(uri: Uri): String {
        return try {
            DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: uri.toString()
        } catch (_: Exception) {
            uri.toString()
        }
    }
}

/** Thrown when SAF access to a requested directory/file fails for any reason. */
class SafAccessException(message: String) : Exception(message)
