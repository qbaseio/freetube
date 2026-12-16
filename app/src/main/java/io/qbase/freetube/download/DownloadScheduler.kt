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
        return jobs.schedule(job) == JobScheduler.RESULT_SUCCESS
    }

    fun cancel(id: Long) = jobs.cancel(jobId(id))

    private companion object {
        const val BACKOFF_MS = 30_000L
        fun jobId(id: Long) = id.toInt()
    }
}
