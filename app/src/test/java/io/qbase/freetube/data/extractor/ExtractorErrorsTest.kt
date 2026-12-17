package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.SocketTimeoutException

class ExtractorErrorsTest {
    @Test fun `age restricted`() = assertEquals(AppError.AgeRestricted, AgeRestrictedContentException("x").toAppError())
    @Test fun `geo blocked`() = assertEquals(AppError.GeoBlocked, GeographicRestrictionException("x").toAppError())
    @Test fun `recaptcha`() = assertEquals(AppError.BotCheck, ReCaptchaException("x", "https://y").toAppError())
    @Test fun `private is unavailable`() = assertTrue(PrivateContentException("x").toAppError() is AppError.Unavailable)
    @Test fun `not available`() = assertTrue(ContentNotAvailableException("x").toAppError() is AppError.Unavailable)
    @Test fun `parsing is broken extraction`() = assertTrue(ParsingException("x").toAppError() is AppError.ExtractionBroken)
    @Test fun `io is network`() = assertEquals(AppError.Network, IOException("x").toAppError())
    @Test fun `timeout is network`() = assertEquals(AppError.Network, SocketTimeoutException().toAppError())
    @Test fun `unknown is broken extraction`() = assertTrue(IllegalStateException("x").toAppError() is AppError.ExtractionBroken)

    @Test
    fun `logs the original exception, except network errors`() {
        val records = mutableListOf<java.util.logging.LogRecord>()
        val handler = object : java.util.logging.Handler() {
            override fun publish(record: java.util.logging.LogRecord) { records += record }
            override fun flush() = Unit
            override fun close() = Unit
        }
        errorLog.addHandler(handler)
        try {
            val broken = ParsingException("could not get kiosk")
            broken.toAppError()
            java.io.IOException("offline").toAppError()
            ContentNotAvailableException("removed").toAppError()

            assertEquals(2, records.size)
            assertEquals(java.util.logging.Level.WARNING, records[0].level)
            assertSame(broken, records[0].thrown)
            assertTrue(records[1].message.contains("removed"))
        } finally {
            errorLog.removeHandler(handler)
        }
    }
}
