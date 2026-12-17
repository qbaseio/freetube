package io.qbase.freetube.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.MainActivity
import io.qbase.freetube.R
import javax.inject.Inject
import javax.inject.Singleton

/** Notifications of the download jobs (required for user-initiated jobs) and their results. */
@Singleton
class DownloadNotifications @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun ensureChannels() {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.notif_channel_downloads), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_RESULT, context.getString(R.string.notif_channel_download_results), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    /** The job's notification: what is happening, with a progress bar. */
    fun progress(progress: DownloadProgress?): Notification {
        ensureChannels()
        val text = when (progress?.status) {
            null, DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_NETWORK -> R.string.download_status_queued
            DownloadStatus.RESOLVING -> R.string.download_status_resolving
            DownloadStatus.PROCESSING -> R.string.download_status_processing
            else -> R.string.download_status_downloading
        }
        val fraction = progress?.fraction
        return Notification.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(progress?.title ?: context.getString(R.string.download_preparing))
            .setContentText(context.getString(text))
            .setProgress(PROGRESS_MAX, ((fraction ?: 0f) * PROGRESS_MAX).toInt(), fraction == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openDownloads())
            .build()
    }

    fun completed(id: Long, result: DownloadResult.Completed) = post(
        id,
        Notification.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(context.getString(R.string.download_done_title))
            .setContentText(result.fileName)
            .setAutoCancel(true)
            .setContentIntent(openDownloads())
            .build(),
    )

    fun failed(id: Long, result: DownloadResult.Failed) {
        val reason = context.getString(failureText(result.error))
        post(
            id,
            Notification.Builder(context, CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(context.getString(R.string.download_failed_title, result.title))
                .setContentText(reason)
                .setStyle(Notification.BigTextStyle().bigText(reason))
                .setAutoCancel(true)
                .setContentIntent(openDownloads())
                .build(),
        )
    }

    private fun post(id: Long, notification: Notification) {
        // Without POST_NOTIFICATIONS this is a no-op; the Downloads screen still shows the result.
        runCatching { manager.notify(resultId(id), notification) }
    }

    private fun openDownloads(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL_PROGRESS = "downloads"
        const val CHANNEL_RESULT = "download_results"
        private const val PROGRESS_MAX = 1000

        fun jobId(id: Long) = (JOB_NOTIFICATION_BASE + id).toInt()
        fun resultId(id: Long) = (RESULT_NOTIFICATION_BASE + id).toInt()
        private const val JOB_NOTIFICATION_BASE = 100_000L
        private const val RESULT_NOTIFICATION_BASE = 200_000_000L

        fun failureText(error: DownloadError) = when (error) {
            DownloadError.FOLDER_ACCESS_LOST -> R.string.download_error_folder
            DownloadError.NETWORK -> R.string.download_error_network
            DownloadError.UNAVAILABLE -> R.string.download_error_unavailable
            DownloadError.NO_MATCHING_STREAM -> R.string.download_error_no_stream
            DownloadError.PROCESSING -> R.string.download_error_processing
            DownloadError.STORAGE_FULL -> R.string.download_error_storage
        }
    }
}
