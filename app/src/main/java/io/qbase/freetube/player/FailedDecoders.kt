package io.qbase.freetube.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.concurrent.ConcurrentHashMap

/**
 * Decoders that failed while decoding, skipped for the rest of the process (DESIGN.md §7.1).
 *
 * Media3's decoder fallback only covers decoders that fail to *start*. A decoder that starts and then fails on the
 * first frames (the emulator's `c2.goldfish.*` decoders without a host GPU, or a broken hardware decoder on a
 * phone) ends playback with `ERROR_CODE_DECODING_FAILED`. [PlaybackService] then adds the decoder here and prepares
 * again; [selector] leaves it out, so the next decoder for the format (usually Android's software one) takes over.
 */
@UnstableApi
object FailedDecoders {
    private val names: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Records [name] as failed; false if it was already recorded (then retrying won't help). */
    fun add(name: String): Boolean = names.add(name)

    /** Media3's default decoder list without the failed decoders. Called on the playback thread. */
    val selector = MediaCodecSelector { mimeType, secure, tunneling ->
        skipFailedDecoders(MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling), names.toSet()) { it.name }
    }
}

/**
 * [decoders] without those named in [failed], in the same order. If that leaves none, all of them: playing with a
 * decoder that failed before still beats reporting the format as unsupported, and its error shows again.
 */
fun <T> skipFailedDecoders(decoders: List<T>, failed: Set<String>, name: (T) -> String): List<T> =
    decoders.filterNot { name(it) in failed }.ifEmpty { decoders }

/** The decoder behind a decoding failure, if this is one. */
@UnstableApi
fun PlaybackException.failedDecoderName(): String? {
    if (errorCode != PlaybackException.ERROR_CODE_DECODING_FAILED) return null
    return generateSequence<Throwable>(cause) { it.cause }
        .filterIsInstance<MediaCodecDecoderException>()
        .firstNotNullOfOrNull { it.codecInfo?.name }
}
