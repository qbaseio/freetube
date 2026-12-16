package io.qbase.freetube.player

import android.media.MediaCodecList

/** Video codec families this device decodes in hardware. Software decoding of VP9/AV1 drains battery. */
object HardwareCodecs {
    val families: Set<VideoCodecFamily> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && it.isHardwareAccelerated }
            .flatMap { it.supportedTypes.asList() }
            .mapNotNull {
                when (it.lowercase()) {
                    "video/avc" -> VideoCodecFamily.H264
                    "video/x-vnd.on2.vp9" -> VideoCodecFamily.VP9
                    "video/av01" -> VideoCodecFamily.AV1
                    else -> null
                }
            }
            .toSet()
    }
}
