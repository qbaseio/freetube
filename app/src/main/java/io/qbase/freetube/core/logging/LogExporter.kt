package io.qbase.freetube.core.logging

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.BuildConfig
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Writes log lines to a file in `cache/logs/` for sharing, shared through the app's FileProvider
 * (DESIGN.md §15.4). Older exports are deleted first, so at most one is kept.
 */
class LogExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun export(entries: List<LogEntry>): Uri = withContext(io) {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val now = Date()
        val file = File(dir, "freetube-logs-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)}.txt")
        val header = listOf(
            "FreeTube ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}",
            "Exported ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(now)} · ${entries.size} lines",
        )
        file.writeText(formatLogExport(header, entries))
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    private companion object {
        const val DIR = "logs"
    }
}
