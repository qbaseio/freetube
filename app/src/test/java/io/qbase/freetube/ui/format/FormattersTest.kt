package io.qbase.freetube.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormattersTest {
    private fun c(v: Long) = compactCount(v, Locale.US)

    @Test fun `small counts unchanged`() {
        assertEquals("0", c(0)); assertEquals("999", c(999))
    }

    @Test fun thousands() {
        assertEquals("1K", c(1_000)); assertEquals("1.2K", c(1_299)); assertEquals("9.9K", c(9_999))
        assertEquals("12K", c(12_999)); assertEquals("999K", c(999_999))
    }

    @Test fun `millions and billions`() {
        assertEquals("1M", c(1_000_000)); assertEquals("1.2M", c(1_299_999)); assertEquals("451M", c(451_486_976))
        assertEquals("3.4B", c(3_456_000_000)); assertEquals("12B", c(12_000_000_000))
    }

    @Test fun `decimal separator follows locale`() = assertEquals("1,2K", compactCount(1_200, Locale.GERMANY))

    @Test fun durations() {
        assertEquals("0:00", formatDuration(0)); assertEquals("0:59", formatDuration(59))
        assertEquals("10:05", formatDuration(605)); assertEquals("1:02:03", formatDuration(3_723))
    }

    @Test fun `plural quantity clamps to Int`() = assertEquals(Int.MAX_VALUE, pluralQuantity(Long.MAX_VALUE))
}
