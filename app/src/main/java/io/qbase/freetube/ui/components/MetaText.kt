package io.qbase.freetube.ui.components

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import io.qbase.freetube.R
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.ui.format.compactCount
import io.qbase.freetube.ui.format.pluralQuantity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun viewCountText(count: Long, isLive: Boolean = false): String =
    pluralStringResource(
        if (isLive) R.plurals.watching_count else R.plurals.view_count,
        pluralQuantity(count),
        compactCount(count),
    )

@Composable
fun subscriberCountText(count: Long): String =
    pluralStringResource(R.plurals.subscriber_count, pluralQuantity(count), compactCount(count))

@Composable
fun videoCountText(count: Long): String =
    pluralStringResource(R.plurals.video_count, pluralQuantity(count), compactCount(count))

/**
 * YouTube's relative text ("2 days ago") when available. Otherwise, from the timestamp: relative for the last
 * 30 days ("3 hours ago"), the localized date before that.
 */
fun uploadText(video: VideoSummary, nowMs: Long = System.currentTimeMillis()): String? =
    video.uploadedText ?: video.uploadedAtEpochMs?.let {
        if (nowMs - it in 0..RELATIVE_DATE_LIMIT_MS) {
            DateUtils.getRelativeTimeSpanString(it, nowMs, DateUtils.MINUTE_IN_MILLIS).toString()
        } else {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
        }
    }

private const val RELATIVE_DATE_LIMIT_MS = 30 * DateUtils.DAY_IN_MILLIS

/** "1.2M views · 3 days ago". */
@Composable
fun videoStatsLine(video: VideoSummary): String =
    listOfNotNull(video.viewCount?.let { viewCountText(it, video.isLive) }, uploadText(video))
        .joinToString(" · ")
