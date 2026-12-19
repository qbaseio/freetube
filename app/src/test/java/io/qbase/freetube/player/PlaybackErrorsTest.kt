package io.qbase.freetube.player

import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.AppException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class PlaybackErrorsTest {
    private val all = listOf(
        AppError.AgeRestricted, AppError.GeoBlocked, AppError.Unavailable(null),
        AppError.BotCheck(null), AppError.BotCheck("https://www.google.com/sorry/index?continue=https%3A%2F%2Fwww.youtube.com%2F&q=EgQ"),
        AppError.ExtractionBroken(null), AppError.Network, AppError.InvalidInput(""),
    )

    @Test
    fun `every error survives the trip as a message`() {
        all.forEach { error ->
            // In the service process: the real exception chain.
            assertEquals(error, PlaybackErrors.fromCause(ResolvingMediaSource.ResolveException(AppException(error))))
            // In a controller: only the cause's message is left.
            assertEquals(error, PlaybackErrors.fromCause(Exception(PlaybackErrors.message(error))))
        }
    }

    @Test
    fun `other errors map to nothing`() {
        assertNull(PlaybackErrors.fromCause(IOException("Response code: 403")))
        assertNull(PlaybackErrors.fromCause(null))
    }
}
