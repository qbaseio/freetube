package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.AppError
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ContentNotSupportedException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Maps extractor and network exceptions to [AppError]. Specific types are checked before their supertypes.
 *
 * The original exception is logged (tag `FreeTube`, `adb logcat -s FreeTube`), since the UI only shows the
 * error kind: an [AppError.ExtractionBroken] with its stack trace, other kinds as one line. Network errors
 * aren't logged, so being offline doesn't flood the log.
 */
fun Throwable.toAppError(): AppError {
    val error = when (this) {
        is AgeRestrictedContentException -> AppError.AgeRestricted
        is GeographicRestrictionException, is UnsupportedContentInCountryException -> AppError.GeoBlocked
        is ReCaptchaException, is SignInConfirmNotBotException -> AppError.BotCheck
        is ContentNotAvailableException -> AppError.Unavailable(message)
        is ContentNotSupportedException -> AppError.Unavailable(message)
        is ExtractionException -> AppError.ExtractionBroken(message)
        is IOException -> AppError.Network
        else -> AppError.ExtractionBroken(message ?: this::class.simpleName)
    }
    when (error) {
        is AppError.ExtractionBroken -> errorLog.log(Level.WARNING, "Extraction failed", this)
        AppError.Network -> Unit
        else -> errorLog.info("$error: ${this::class.java.name}: $message")
    }
    return error
}

/**
 * java.util.logging rather than android.util.Log: Android forwards it to logcat with the logger name as the
 * tag, and it also works in JVM unit tests, which call this mapping.
 */
internal val errorLog: Logger = Logger.getLogger("FreeTube")
