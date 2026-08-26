package com.example.mboxfilemover.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

private const val COPY_BUFFER_SIZE = 1024 * 1024 // 1 MB

/** Result of moving a single file. */
sealed class MoveResult {
    data class Success(val name: String) : MoveResult()
    data class Failure(val name: String, val reason: String) : MoveResult()
}

/**
 * Performs the actual copy -> verify -> delete sequence for a single file,
 * entirely through SAF (ContentResolver + DocumentFile). Never uses
 * java.io.File / File.renameTo() on these Uris, since they are not
 * guaranteed to correspond to any accessible filesystem path.
 *
 * Safety invariant (task requirement #28): the source is only deleted after
 * the destination file has been fully written and verified. If the copy
 * fails or the coroutine is cancelled mid-copy, the source is left intact
 * and any partially-written destination file is cleaned up.
 */
class FileMoveManager(private val context: Context) {

    /**
     * Copies [sourceUri] (a single, non-directory document) into the
     * directory represented by [destinationTreeUri], under [displayName] and
     * [mimeType], reporting progress via [onProgress] (bytesCopied, totalBytes).
     *
     * Returns a [MoveResult] describing whether the file was fully moved.
     */
    suspend fun moveFile(
        sourceUri: Uri,
        displayName: String,
        mimeType: String,
        expectedSize: Long,
        destinationTreeUri: Uri,
        onProgress: suspend (bytesCopied: Long, totalBytes: Long) -> Unit
    ): MoveResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver

        val destinationTree = DocumentFile.fromTreeUri(context, destinationTreeUri)
            ?: return@withContext MoveResult.Failure(
                displayName,
                "Unable to create the destination file."
            )

        // Avoid silently overwriting: if a file with the same name already
        // exists at the destination, create a de-duplicated name instead of
        // failing outright.
        val targetName = uniqueNameFor(destinationTree, displayName)

        val destDoc = try {
            destinationTree.createFile(mimeType.ifBlank { "application/octet-stream" }, targetName)
        } catch (e: Exception) {
            null
        } ?: return@withContext MoveResult.Failure(
            displayName,
            "Unable to create the destination file."
        )

        var copiedBytes = 0L
        try {
            resolver.openInputStream(sourceUri)?.use { input ->
                resolver.openOutputStream(destDoc.uri)?.use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive() // supports cancellation
                        val count = input.read(buffer)
                        if (count == -1) break
                        output.write(buffer, 0, count)
                        copiedBytes += count
                        onProgress(copiedBytes, expectedSize.coerceAtLeast(1))
                    }
                    output.flush()
                } ?: throw IOException("Unable to open destination for writing.")
            } ?: throw IOException("This file is no longer available.")
        } catch (e: Exception) {
            // Copy failed or was cancelled - clean up the partial destination
            // file and make absolutely sure the source is left untouched.
            safeDelete(destDoc.uri)
            val message = when {
                !sourceExists(sourceUri) -> "This file is no longer available."
                isOutOfSpace(e) -> "There isn't enough storage space to complete the move."
                else -> "The file could not be copied. The original file was not deleted."
            }
            return@withContext MoveResult.Failure(displayName, message)
        }

        // --- Verification step (task requirement #15) ---
        val verified = verifyCopy(destDoc.uri, expectedSize, copiedBytes)
        if (!verified) {
            safeDelete(destDoc.uri)
            return@withContext MoveResult.Failure(
                displayName,
                "The file could not be copied. The original file was not deleted."
            )
        }

        // --- Only now is it safe to delete the source ---
        val sourceDoc = DocumentFile.fromSingleUri(context, sourceUri)
        val deleted = try {
            sourceDoc?.delete() == true
        } catch (e: Exception) {
            false
        }

        if (!deleted) {
            return@withContext MoveResult.Failure(
                displayName,
                "The file was copied successfully, but Android did not allow the original file to be deleted."
            )
        }

        MoveResult.Success(displayName)
    }

    private fun uniqueNameFor(destinationTree: DocumentFile, desiredName: String): String {
        val existingNames = destinationTree.listFiles().mapNotNull { it.name }.toSet()
        if (desiredName !in existingNames) return desiredName

        val dotIndex = desiredName.lastIndexOf('.')
        val base = if (dotIndex > 0) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (dotIndex > 0) desiredName.substring(dotIndex) else ""

        var counter = 1
        var candidate: String
        do {
            candidate = "$base ($counter)$ext"
            counter++
        } while (candidate in existingNames)
        return candidate
    }

    private fun verifyCopy(destUri: Uri, expectedSize: Long, actualCopiedBytes: Long): Boolean {
        val destDoc = DocumentFile.fromSingleUri(context, destUri) ?: return false
        if (!destDoc.exists()) return false

        val destSize = destDoc.length()
        // Some providers report 0/-1 for length() (size not always known in
        // advance for content:// sources), so fall back to comparing the
        // number of bytes we actually streamed against the destination size
        // when the reported expected size is unreliable.
        return when {
            expectedSize > 0 -> destSize == expectedSize
            else -> destSize == actualCopiedBytes
        }
    }

    private fun sourceExists(sourceUri: Uri): Boolean {
        return try {
            DocumentFile.fromSingleUri(context, sourceUri)?.exists() == true
        } catch (_: Exception) {
            false
        }
    }

    private fun safeDelete(uri: Uri) {
        try {
            DocumentFile.fromSingleUri(context, uri)?.delete()
        } catch (_: Exception) {
            // Best-effort cleanup only.
        }
    }

    private fun isOutOfSpace(e: Exception): Boolean {
        val message = e.message?.lowercase().orEmpty()
        return message.contains("enospc") ||
            message.contains("no space") ||
            message.contains("space left")
    }
}
