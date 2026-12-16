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

/** Maps extractor and network exceptions to [AppError]. Specific types are checked before their supertypes. */
fun Throwable.toAppError(): AppError = when (this) {
    is AgeRestrictedContentException -> AppError.AgeRestricted
    is GeographicRestrictionException, is UnsupportedContentInCountryException -> AppError.GeoBlocked
    is ReCaptchaException, is SignInConfirmNotBotException -> AppError.BotCheck
    is ContentNotAvailableException -> AppError.Unavailable(message)
    is ContentNotSupportedException -> AppError.Unavailable(message)
    is ExtractionException -> AppError.ExtractionBroken(message)
    is IOException -> AppError.Network
    else -> AppError.ExtractionBroken(message ?: this::class.simpleName)
}
