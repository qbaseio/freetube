package io.qbase.freetube.player

import org.junit.Assert.assertEquals
import org.junit.Test

class FailedDecodersTest {
    private val decoders = listOf("c2.goldfish.h264.decoder", "c2.android.avc.decoder", "OMX.google.h264.decoder")

    @Test
    fun keepsAllWhenNoneFailed() {
        assertEquals(decoders, skipFailedDecoders(decoders, emptySet()) { it })
    }

    @Test
    fun skipsFailedDecodersKeepingOrder() {
        assertEquals(
            listOf("c2.android.avc.decoder", "OMX.google.h264.decoder"),
            skipFailedDecoders(decoders, setOf("c2.goldfish.h264.decoder", "c2.qti.avc.decoder")) { it },
        )
    }

    @Test
    fun keepsAllWhenEveryDecoderFailed() {
        assertEquals(decoders, skipFailedDecoders(decoders, decoders.toSet()) { it })
    }

    @Test
    fun emptyStaysEmpty() {
        assertEquals(emptyList<String>(), skipFailedDecoders(emptyList<String>(), setOf("x")) { it })
    }
}
