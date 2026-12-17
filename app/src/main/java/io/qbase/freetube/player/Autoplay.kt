package io.qbase.freetube.player

import io.qbase.freetube.core.model.VideoSummary

/**
 * The related video to play when the queue ends and "Autoplay related videos" is on (DESIGN.md §7.4): the first
 * one that is neither live nor a Short and isn't in the queue already (so two videos can't ping-pong).
 */
fun pickAutoplayNext(related: List<VideoSummary>, queuedIds: Set<String>): VideoSummary? =
    related.firstOrNull { !it.isLive && !it.isShort && it.id !in queuedIds }
