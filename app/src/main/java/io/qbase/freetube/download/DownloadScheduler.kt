package io.qbase.freetube.download

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.data.prefs.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One user-initiated data transfer job per download (DESIGN.md §6.5). User-initiated jobs can only be
 * scheduled while the app is visible, so every call comes from a user action in the UI.
 */
@Singleton
class DownloadScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val jobs = context.getSystemService(JobScheduler::class.java)

    /** @return false if the system refused the job. */
    suspend fun schedule(id: Long, estimatedBytes: Long?): Boolean {
        val wifiOnly = settings.settings.first().downloadWifiOnly
        val job = JobInfo.Builder(jobId(id), ComponentName(context, DownloadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setEstimatedNetworkBytes(estimatedBytes ?: JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), 0)
            .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_LINEAR)
            .setPersisted(true)
            .setExtras(PersistableBundle().apply { putLong(DownloadJobService.EXTRA_ID, id) })
            .build()
        return try {
            jobs.schedule(job) == JobScheduler.RESULT_SUCCESS
        } catch (_: IllegalStateException) {
            // More than the system's limit of scheduled jobs per app.
            false
        }
    }

    /** How many more downloads can be scheduled now: the system allows [MAX_JOBS] pending jobs per app. */
    fun freeSlots(): Int = (MAX_JOBS - JOB_MARGIN - jobs.allPendingJobs.size).coerceAtLeast(0)

    /** Downloads that have a job, waiting or running. */
    fun scheduledIds(): Set<Long> = jobs.allPendingJobs.map { it.extras.getLong(DownloadJobService.EXTRA_ID, -1) }.toSet()

    fun cancel(id: Long) = jobs.cancel(jobId(id))

    private companion object {
        const val BACKOFF_MS = 30_000L
        /** JobScheduler refuses more than 150 pending jobs per app (`IllegalStateException`). */
        const val MAX_JOBS = 150
        /** Kept free so a single download, or a resume, still fits after a batch. */
        const val JOB_MARGIN = 10
        fun jobId(id: Long) = id.toInt()
    }
}
