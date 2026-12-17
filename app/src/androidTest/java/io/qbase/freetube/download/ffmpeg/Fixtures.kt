package io.qbase.freetube.download.ffmpeg

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Small media files made on the device with Android's own encoders, shaped like YouTube's DASH streams:
 * one stream per file (video-only or audio-only), in MP4 or WebM.
 */
object Fixtures {
    private const val WIDTH = 320
    private const val HEIGHT = 240
    private const val FPS = 30
    private const val SAMPLE_RATE = 48_000
    private const val CHANNELS = 2
    private const val TIMEOUT_US = 10_000L

    fun h264Mp4(out: File, seconds: Int) = video(MediaFormat.MIMETYPE_VIDEO_AVC, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, out, seconds)
    fun vp9Webm(out: File, seconds: Int) = video(MediaFormat.MIMETYPE_VIDEO_VP9, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, out, seconds)
    fun aacM4a(out: File, seconds: Int) = audio(MediaFormat.MIMETYPE_AUDIO_AAC, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, out, seconds)
    fun opusWebm(out: File, seconds: Int) = audio(MediaFormat.MIMETYPE_AUDIO_OPUS, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, out, seconds)

    fun jpeg(out: File): File = out.apply {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun video(mime: String, container: Int, out: File, seconds: Int): File {
        val format = MediaFormat.createVideoFormat(mime, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 300_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val frames = seconds * FPS
        encode(format, container, out, inputs = frames) { codec, index, n ->
            // A moving gradient, so frames differ.
            val image = codec.getInputImage(index)!!
            val y = image.planes[0]
            for (row in 0 until HEIGHT) for (col in 0 until WIDTH) {
                y.buffer.put(row * y.rowStride + col * y.pixelStride, ((col + row + n * 4) and 0xff).toByte())
            }
            for (p in 1..2) {
                val plane = image.planes[p]
                for (row in 0 until HEIGHT / 2) for (col in 0 until WIDTH / 2) {
                    plane.buffer.put(row * plane.rowStride + col * plane.pixelStride, 128.toByte())
                }
            }
            n * 1_000_000L / FPS to WIDTH * HEIGHT * 3 / 2
        }
        return out
    }

    private fun audio(mime: String, container: Int, out: File, seconds: Int): File {
        val format = MediaFormat.createAudioFormat(mime, SAMPLE_RATE, CHANNELS).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }
        }
        val framesPerBuffer = 960
        val buffers = seconds * SAMPLE_RATE / framesPerBuffer
        encode(format, container, out, inputs = buffers) { codec, index, n ->
            val buffer = codec.getInputBuffer(index)!!
            buffer.clear()
            for (i in 0 until framesPerBuffer) {
                val t = (n * framesPerBuffer + i).toDouble() / SAMPLE_RATE
                val sample = (sin(2 * PI * 440 * t) * 8000).toInt().toShort()
                repeat(CHANNELS) { buffer.putShort(sample) }
            }
            n * framesPerBuffer * 1_000_000L / SAMPLE_RATE to framesPerBuffer * CHANNELS * 2
        }
        return out
    }

    /** Encodes [inputs] buffers filled by [fill] (returns presentation time and size) into a one-track file. */
    private fun encode(
        format: MediaFormat,
        container: Int,
        out: File,
        inputs: Int,
        fill: (MediaCodec, Int, Int) -> Pair<Long, Int>,
    ) {
        val codec = MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(out.path, container)
        var track = -1
        var queued = 0
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        if (queued == inputs) {
                            codec.queueInputBuffer(index, 0, 0, queued * 1L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val (ptsUs, size) = fill(codec, index, queued)
                            codec.queueInputBuffer(index, 0, size, ptsUs, 0)
                            queued++
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    index >= 0 -> {
                        val data = codec.getOutputBuffer(index)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            muxer.writeSampleData(track, data, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            codec.stop()
            codec.release()
            if (track >= 0) muxer.stop()
            muxer.release()
        }
    }
}
