package io.qbase.freetube.data.sponsorblock

import io.qbase.freetube.core.model.PlannedSegment
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.core.model.SegmentCategory
import io.qbase.freetube.core.model.SkipSegment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/** Pure parts of the SponsorBlock client (DESIGN.md §14.1), unit-tested. */
object SponsorBlockApi {
    private val json = Json { ignoreUnknownKeys = true }

    /** First 4 hex characters of sha256(videoId): the server learns only this prefix, shared by many videos. */
    fun hashPrefix(videoId: String): String =
        MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(4)

    /** `GET <server>/api/skipSegments/<prefix>?categories=[…]` for the categories that aren't off. */
    fun url(server: String, videoId: String, categories: Collection<SegmentCategory>): String {
        val list = categories.joinToString(",", "[", "]") { "\"${it.apiName}\"" }
        return "${server.trimEnd('/')}/api/skipSegments/${hashPrefix(videoId)}?categories=" +
            java.net.URLEncoder.encode(list, Charsets.UTF_8)
    }

    @Serializable
    private data class VideoEntry(val videoID: String, val segments: List<Segment> = emptyList())

    @Serializable
    private data class Segment(val category: String, val actionType: String = "skip", val segment: List<Double>)

    /** The skip segments of [videoId] in a response for its hash prefix (which also lists other videos). */
    fun parse(body: String, videoId: String): List<SkipSegment> =
        json.decodeFromString<List<VideoEntry>>(body)
            .firstOrNull { it.videoID == videoId }
            ?.segments.orEmpty()
            .mapNotNull { s ->
                val category = SegmentCategory.fromApi(s.category) ?: return@mapNotNull null
                // "mute", "full" (the whole video is sponsored), "poi" and "chapter" aren't skips.
                if (s.actionType != "skip" || s.segment.size != 2) return@mapNotNull null
                val start = (s.segment[0] * 1000).toLong()
                val end = (s.segment[1] * 1000).toLong()
                if (end > start) SkipSegment(start, end, category) else null
            }
            .sortedBy { it.startMs }
}

/**
 * Which segments to act on (DESIGN.md §14.2): those whose category isn't off, at least a second long, and not
 * ending within a second of the video's end (skipping those would jump straight past the end). Overlapping
 * segments with the same action are merged, so one skip covers them.
 */
fun planSegments(
    segments: List<SkipSegment>,
    actions: Map<SegmentCategory, SegmentAction>,
    durationMs: Long?,
): List<PlannedSegment> {
    val kept = segments
        .map { PlannedSegment(it, actions[it.category] ?: SegmentAction.OFF) }
        .filter { it.action != SegmentAction.OFF }
        .filter { it.segment.endMs - it.segment.startMs >= MIN_SEGMENT_MS }
        .filter { durationMs == null || durationMs <= 0 || it.segment.endMs < durationMs - END_MARGIN_MS }
        .sortedBy { it.segment.startMs }
    val merged = mutableListOf<PlannedSegment>()
    for (p in kept) {
        val last = merged.lastOrNull()
        if (last != null && last.action == p.action && p.segment.startMs <= last.segment.endMs) {
            merged[merged.lastIndex] = last.copy(segment = last.segment.copy(endMs = maxOf(last.segment.endMs, p.segment.endMs)))
        } else {
            merged += p
        }
    }
    return merged
}

private const val MIN_SEGMENT_MS = 1_000L
private const val END_MARGIN_MS = 1_000L
