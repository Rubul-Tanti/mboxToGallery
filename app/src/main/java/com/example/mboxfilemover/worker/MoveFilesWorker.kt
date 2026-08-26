package com.example.mboxfilemover.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.mboxfilemover.MainActivity
import com.example.mboxfilemover.R
import com.example.mboxfilemover.data.FileMoveManager
import com.example.mboxfilemover.data.MoveResult

/**
 * WorkManager worker that moves one or more files from the Mbox SAF tree to
 * a user-chosen destination tree. Runs off the UI thread, survives brief
 * backgrounding (via a foreground notification for long copies), reports
 * progress through WorkManager's progress API, and supports cancellation.
 *
 * Architecture (task requirement #16):
 *   UI -> ViewModel -> MoveFilesWorker -> FileMoveManager -> SAF
 */
class MoveFilesWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_SOURCE_URIS = "source_uris"
        const val KEY_SOURCE_NAMES = "source_names"
        const val KEY_SOURCE_MIME_TYPES = "source_mime_types"
        const val KEY_SOURCE_SIZES = "source_sizes"
        const val KEY_DESTINATION_URI = "destination_uri"

        const val KEY_PROGRESS_FRACTION = "progress_fraction"
        const val KEY_PROGRESS_FILE_NAME = "progress_file_name"
        const val KEY_PROGRESS_FILE_INDEX = "progress_file_index"
        const val KEY_PROGRESS_FILE_TOTAL = "progress_file_total"
        const val KEY_PROGRESS_BYTES_MOVED = "progress_bytes_moved"
        const val KEY_PROGRESS_TOTAL_BYTES = "progress_total_bytes"

        const val KEY_RESULT_SUCCEEDED_NAMES = "result_succeeded_names"
        const val KEY_RESULT_FAILED_NAMES = "result_failed_names"
        const val KEY_RESULT_FAILED_REASONS = "result_failed_reasons"

        private const val NOTIFICATION_CHANNEL_ID = "mbox_move_channel"
        private const val NOTIFICATION_ID = 42
    }

    private val fileMoveManager = FileMoveManager(appContext)

    override suspend fun doWork(): Result {
        val sourceUriStrings = inputData.getStringArray(KEY_SOURCE_URIS) ?: emptyArray()
        val sourceNames = inputData.getStringArray(KEY_SOURCE_NAMES) ?: emptyArray()
        val sourceMimeTypes = inputData.getStringArray(KEY_SOURCE_MIME_TYPES) ?: emptyArray()
        val sourceSizes = inputData.getLongArray(KEY_SOURCE_SIZES) ?: LongArray(0)
        val destinationUriString = inputData.getString(KEY_DESTINATION_URI)
            ?: return Result.failure(
                workDataOf(KEY_RESULT_FAILED_REASONS to arrayOf("No destination was selected."))
            )
        val destinationUri = Uri.parse(destinationUriString)

        if (sourceUriStrings.isEmpty()) {
            return Result.failure()
        }

        setForeground(createForegroundInfo(sourceNames.firstOrNull().orEmpty(), 0))

        val succeeded = mutableListOf<String>()
        val failed = mutableListOf<Pair<String, String>>()

        for (index in sourceUriStrings.indices) {
            if (isStopped) break

            val name = sourceNames.getOrElse(index) { "file" }
            val mimeType = sourceMimeTypes.getOrElse(index) { "application/octet-stream" }
            val size = sourceSizes.getOrElse(index) { 0L }
            val sourceUri = Uri.parse(sourceUriStrings[index])

            setForeground(createForegroundInfo(name, index + 1, sourceUriStrings.size))

            val result = fileMoveManager.moveFile(
                sourceUri = sourceUri,
                displayName = name,
                mimeType = mimeType,
                expectedSize = size,
                destinationTreeUri = destinationUri
            ) { bytesCopied, totalBytes ->
                setProgress(
                    workDataOf(
                        KEY_PROGRESS_FRACTION to (bytesCopied.toFloat() / totalBytes.toFloat()),
                        KEY_PROGRESS_FILE_NAME to name,
                        KEY_PROGRESS_FILE_INDEX to (index + 1),
                        KEY_PROGRESS_FILE_TOTAL to sourceUriStrings.size,
                        KEY_PROGRESS_BYTES_MOVED to bytesCopied,
                        KEY_PROGRESS_TOTAL_BYTES to totalBytes
                    )
                )
            }

            when (result) {
                is MoveResult.Success -> succeeded.add(result.name)
                is MoveResult.Failure -> failed.add(result.name to result.reason)
            }
        }

        val outputData = workDataOf(
            KEY_RESULT_SUCCEEDED_NAMES to succeeded.toTypedArray(),
            KEY_RESULT_FAILED_NAMES to failed.map { it.first }.toTypedArray(),
            KEY_RESULT_FAILED_REASONS to failed.map { it.second }.toTypedArray()
        )

        return if (isStopped) {
            // Cancelled by the user - whatever completed so far is still
            // valid (copy-then-delete already guarantees no partial state),
            // just stop cleanly instead of reporting a hard failure.
            Result.success(outputData)
        } else if (failed.isEmpty()) {
            Result.success(outputData)
        } else if (succeeded.isNotEmpty()) {
            // Partial success: report as success with details so the UI can
            // show "X succeeded, Y failed" rather than a blanket failure.
            Result.success(outputData)
        } else {
            Result.failure(outputData)
        }
    }

    private fun createForegroundInfo(
        currentFileName: String,
        fileIndex: Int,
        totalFiles: Int = 1
    ): ForegroundInfo {
        val notificationManager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "File moves",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while Mbox files are being moved."
            }
            notificationManager.createNotificationChannel(channel)
        }

        val contentIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            android.content.Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (totalFiles > 1) {
            "Moving file $fileIndex of $totalFiles"
        } else {
            "Moving file"
        }

        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(currentFileName)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .setProgress(0, 0, true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }
}
