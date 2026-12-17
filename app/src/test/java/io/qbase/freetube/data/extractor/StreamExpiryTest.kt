package io.qbase.freetube.data.extractor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

class StreamExpiryTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `uses expire query parameter minus safety margin`() {
        val url = "https://rr1.googlevideo.com/videoplayback?expire=1800021600&itag=137"
        assertEquals(1_800_021_600_000L - TimeUnit.MINUTES.toMillis(10), streamExpiryEpochMs(url, now))
    }

    @Test
    fun `expire as first parameter`() {
        val url = "https://rr1.googlevideo.com/videoplayback?expire=1800021600"
        assertEquals(1_800_021_600_000L - TimeUnit.MINUTES.toMillis(10), streamExpiryEpochMs(url, now))
    }

    @Test
    fun `falls back to five hours without expire parameter`() {
        assertEquals(now + TimeUnit.HOURS.toMillis(5), streamExpiryEpochMs("https://example.com/a?itag=1", now))
    }

    @Test
    fun `falls back to five hours without url`() {
        assertEquals(now + TimeUnit.HOURS.toMillis(5), streamExpiryEpochMs(null, now))
    }

    @Test
    fun `ignores parameters that only end in expire`() {
        val url = "https://example.com/a?noexpire=1800021600"
        assertEquals(now + TimeUnit.HOURS.toMillis(5), streamExpiryEpochMs(url, now))
    }
}
