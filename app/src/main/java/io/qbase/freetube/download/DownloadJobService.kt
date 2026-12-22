package io.qbase.freetube.download

import android.app.job.JobParameters
import android.app.job.JobService
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Runs download jobs (DESIGN.md §6.5). At most `download.maxConcurrent` run at once; the others wait
 * inside their job, showing "Queued". A job stopped by the system (network lost, quota) is rescheduled
 * and resumes from its part files; one canceled by the app (pause, cancel) is not.
 */
@AndroidEntryPoint
class DownloadJobService : JobService() {
    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var notifications: DownloadNotifications
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var dao: DownloadDao
    @Inject lateinit var http: ChunkedHttpDownloader

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val id = params.extras.getLong(EXTRA_ID, -1)
        if (id < 0) return false
        // A user-initiated job must show its notification right away.
        setNotification(params, DownloadNotifications.jobId(id), notifications.progress(null), JOB_END_NOTIFICATION_POLICY_REMOVE)

        running[params.jobId] = scope.launch {
            // This run may follow a network change: pooled connections from before it can be dead.
            http.dropIdleConnections()
            var lastUpdate = 0L
            val result = withSlot(id) {
                var attempt: DownloadResult
                do {
                    attempt = engine.run(id) { progress ->
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= NOTIFICATION_INTERVAL_MS || progress.status != DownloadStatus.DOWNLOADING) {
                            lastUpdate = now
                            setNotification(params, DownloadNotifications.jobId(id), notifications.progress(progress), JOB_END_NOTIFICATION_POLICY_REMOVE)
                        }
                    }
                    // A network error while offline: finishing now would cost a backoff. Wait for the network
                    // instead; if it stays away, the system stops the job and restarts it when it is back.
                } while (attempt == DownloadResult.Retry && awaitNetwork())
                attempt
            }
            when (result) {
                is DownloadResult.Completed -> notifications.completed(id, result)
                is DownloadResult.Failed -> notifications.failed(id, result)
                DownloadResult.Retry, DownloadResult.NotRunnable -> Unit
            }
            running.remove(params.jobId)
            jobFinished(params, result == DownloadResult.Retry)
        }
        return true
    }

    override fun onNetworkChanged(params: JobParameters) {
        // The job moved to another network (e.g. mobile data to Wi-Fi): don't reuse the old one's connections.
        scope.launch { http.dropIdleConnections() }
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        val id = params.extras.getLong(EXTRA_ID, -1)
        // NonCancellable: the service is destroyed right after its last job stops, and the status must still be saved.
        return when (params.stopReason) {
            // Paused or canceled from the app: the repository already set the status.
            JobParameters.STOP_REASON_CANCELLED_BY_APP -> false
            // Stopped from the system's task manager: treat it like a pause.
            JobParameters.STOP_REASON_USER -> {
                scope.launch(NonCancellable) { dao.setStatus(id, DownloadStatus.PAUSED, System.currentTimeMillis()) }
                false
            }
            else -> {
                scope.launch(NonCancellable) {
                    dao.setStatusIfRunning(id, DownloadStatus.WAITING_FOR_NETWORK, null, null, System.currentTimeMillis())
                }
                true
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Pauses briefly, then waits up to [NETWORK_WAIT_MS] for a validated network. Returns whether there is one. */
    private suspend fun awaitNetwork(): Boolean {
        delay(RETRY_PAUSE_MS)
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val deadline = System.currentTimeMillis() + NETWORK_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) return true
            delay(NETWORK_POLL_MS)
        }
        return false
    }

    /**
     * Waits until download [id] may take one of the `download.maxConcurrent` slots, then runs [block]. Slots go to
     * the lowest waiting id ([nextToRun]), so downloads start in the order they were queued (a playlist batch in its
     * YouTube order) whatever order JobScheduler starts their jobs in.
     */
    private suspend fun <T> withSlot(id: Long, block: suspend () -> T): T {
        val max = settings.settings.first().downloadMaxConcurrent.coerceAtLeast(1)
        slots.update { it.copy(waiting = it.waiting + id) }
        var started = false
        try {
            // Jobs scheduled together start within moments of each other: let the earlier ones register first.
            delay(SETTLE_MS)
            while (true) {
                val state = slots.value
                if (id in nextToRun(state, max)) {
                    if (slots.compareAndSet(state, SlotState(state.waiting - id, state.active + 1))) break
                } else {
                    slots.first { it != state }
                }
            }
            started = true
            return block()
        } finally {
            slots.update { if (started) it.copy(active = it.active - 1) else it.copy(waiting = it.waiting - id) }
        }
    }

    companion object {
        const val EXTRA_ID = "download_id"
        private const val NOTIFICATION_INTERVAL_MS = 1_000L
        private const val NETWORK_WAIT_MS = 60_000L
        private const val NETWORK_POLL_MS = 1_000L
        private const val RETRY_PAUSE_MS = 3_000L
        private const val SETTLE_MS = 500L
        /** Downloads waiting and running in this process. */
        private val slots = MutableStateFlow(SlotState())
    }
}
