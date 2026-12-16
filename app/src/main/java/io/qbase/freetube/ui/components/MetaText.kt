package io.qbase.freetube.ui.components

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

/** YouTube's relative text ("2 days ago") when available, else the localized date. */
fun uploadText(video: VideoSummary): String? =
    video.uploadedText ?: video.uploadedAtEpochMs?.let {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
    }

/** "1.2M views · 3 days ago". */
@Composable
fun videoStatsLine(video: VideoSummary): String =
    listOfNotNull(video.viewCount?.let { viewCountText(it, video.isLive) }, uploadText(video))
        .joinToString(" · ")
