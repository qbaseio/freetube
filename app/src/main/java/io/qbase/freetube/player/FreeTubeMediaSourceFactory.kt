package io.qbase.freetube.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import io.qbase.freetube.core.model.Outcome

/**
 * Builds the MediaSource for a [PlaybackPlan] carried as the MediaItem's tag (set by [PlaybackResolver]).
 * A video that isn't resolved yet (placeholder `freetube://` URI, no plan) becomes a [ResolvingMediaSource], which
 * calls [resolve] when the player prepares it. Items without a plan (downloaded files, `content://`) go to
 * Media3's default factory over [localDataSource].
 *
 * @param cachedDataSource for on-demand media (seek-back is served from the cache).
 * @param liveDataSource for live HLS/DASH, which must not be cached.
 * @param localDataSource for everything else; must handle `content://` (a `DefaultDataSource`).
 */
@UnstableApi
class FreeTubeMediaSourceFactory(
    cachedDataSource: DataSource.Factory,
    liveDataSource: DataSource.Factory,
    localDataSource: DataSource.Factory,
    private val resolve: suspend (videoId: String) -> Outcome<MediaItem>,
) : MediaSource.Factory {

    private val default = DefaultMediaSourceFactory(localDataSource)
    private val dash = DashMediaSource.Factory(cachedDataSource)
    private val progressive = ProgressiveMediaSource.Factory(cachedDataSource)
    private val liveDash = DashMediaSource.Factory(liveDataSource)
    private val liveHls = HlsMediaSource.Factory(liveDataSource)
    private val all: List<MediaSource.Factory> = listOf(default, dash, progressive, liveDash, liveHls)

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = apply {
        all.forEach { it.setDrmSessionManagerProvider(provider) }
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = apply {
        all.forEach { it.setLoadErrorHandlingPolicy(policy) }
    }

    override fun getSupportedTypes(): IntArray = default.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val plan = mediaItem.localConfiguration?.tag as? PlaybackPlan
            ?: return if (MediaItems.isPlaceholder(mediaItem)) {
                ResolvingMediaSource(mediaItem, resolve, ::createMediaSource)
            } else {
                default.createMediaSource(mediaItem)
            }
        return PlanMediaSource(plan, sourceFor(plan, mediaItem))
    }

    private fun sourceFor(plan: PlaybackPlan, mediaItem: MediaItem): MediaSource =
        when (plan) {
            is PlaybackPlan.Dash -> dash.createMediaSource(
                parse(buildDashManifest(plan.video, plan.audio, plan.durationSec)),
                mediaItem,
            )
            is PlaybackPlan.AudioOnly -> dash.createMediaSource(
                parse(buildDashManifest(emptyList(), plan.audio, plan.durationSec)),
                mediaItem,
            )
            is PlaybackPlan.Progressive -> progressive.createMediaSource(mediaItem.withUri(plan.url))
            is PlaybackPlan.Hls -> liveHls.createMediaSource(mediaItem.withUri(plan.url))
            is PlaybackPlan.DashUrl -> liveDash.createMediaSource(mediaItem.withUri(plan.url))
        }

    private fun parse(manifest: String) =
        DashManifestParser().parse(Uri.EMPTY, manifest.byteInputStream())

    private fun MediaItem.withUri(url: String) = buildUpon().setUri(url).build()

    /**
     * Keeps a source only while its item's plan is unchanged. `replaceMediaItem` reuses the current source when
     * [canUpdateMediaItem] says so, and Media3's sources compare only the URI, which is the same placeholder for
     * every resolve of a video: without this, re-resolving after a 403 would keep playing the refused URLs.
     */
    private class PlanMediaSource(private val plan: PlaybackPlan, source: MediaSource) : WrappingMediaSource(source) {
        override fun canUpdateMediaItem(mediaItem: MediaItem): Boolean =
            mediaItem.localConfiguration?.tag == plan && super.canUpdateMediaItem(mediaItem)
    }
}
