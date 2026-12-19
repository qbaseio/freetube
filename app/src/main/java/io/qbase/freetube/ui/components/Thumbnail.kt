package io.qbase.freetube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.qbase.freetube.R
import io.qbase.freetube.ui.format.formatDuration

/** 16:9 video thumbnail with a duration, LIVE or SHORT badge in the corner; [shape] is [RectangleShape] for full-bleed cards. */
@Composable
fun VideoThumbnail(
    url: String?,
    modifier: Modifier = Modifier,
    durationSec: Long? = null,
    isLive: Boolean = false,
    isShort: Boolean = false,
    badgeOverride: String? = null,
    shape: Shape = RoundedCornerShape(8.dp),
    /** Replaces the text badge with an icon (the playlist panel's now-playing mark). */
    badgeIcon: Painter? = null,
    badgeIconDescription: String? = null,
) {
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        val badge = badgeOverride ?: when {
            isLive -> stringResource(R.string.video_live)
            isShort && durationSec == null -> stringResource(R.string.video_short)
            durationSec != null -> formatDuration(durationSec)
            else -> null
        }
        if (badgeIcon != null) {
            Icon(
                badgeIcon,
                contentDescription = badgeIconDescription,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .size(14.dp),
            )
        } else if (badge != null) {
            Text(
                text = badge,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(
                        if (isLive) Color(0xFFCC0000) else Color.Black.copy(alpha = 0.75f),
                        RoundedCornerShape(4.dp),
                    )
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
fun Avatar(url: String?, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
    )
}
