package io.qbase.freetube.player

import io.qbase.freetube.core.model.AppError

/**
 * Carries a resolve failure's [AppError] to controllers. A PlaybackException crosses the session as a bundle
 * that keeps only the class name and message of its cause, so the error kind travels in the message as a code.
 */
object PlaybackErrors {
    private const val PREFIX = "freetube-error:"

    fun message(error: AppError): String = PREFIX + when (error) {
        AppError.AgeRestricted -> "age"
        AppError.GeoBlocked -> "geo"
        is AppError.Unavailable -> "unavailable"
        AppError.BotCheck -> "bot"
        is AppError.ExtractionBroken -> "extraction"
        AppError.Network -> "network"
        is AppError.InvalidInput -> "invalid"
    }

    /** The [AppError] behind a playback error, from the messages along its [cause] chain; null for other errors. */
    fun fromCause(cause: Throwable?): AppError? {
        val code = generateSequence(cause) { it.cause }
            .firstNotNullOfOrNull { it.message?.substringAfter(PREFIX, "")?.takeIf(String::isNotEmpty) }
        return when (code?.substringBefore(' ')) {
            null -> null
            "age" -> AppError.AgeRestricted
            "geo" -> AppError.GeoBlocked
            "unavailable" -> AppError.Unavailable(null)
            "bot" -> AppError.BotCheck
            "network" -> AppError.Network
            "invalid" -> AppError.InvalidInput("")
            else -> AppError.ExtractionBroken(null)
        }
    }
}
