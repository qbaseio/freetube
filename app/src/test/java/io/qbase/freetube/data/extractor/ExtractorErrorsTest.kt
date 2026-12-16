package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.AppError
import org.junit.Assert.assertEquals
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
}
