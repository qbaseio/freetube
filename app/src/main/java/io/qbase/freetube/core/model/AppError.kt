package io.qbase.freetube.core.model

/** Typed errors shown in UI state. Never put raw exceptions in UI state. */
sealed interface AppError {
    data object AgeRestricted : AppError
    data object GeoBlocked : AppError
    /** The video is private, removed, members-only, paid, or otherwise unavailable. */
    data class Unavailable(val reason: String?) : AppError
    /** YouTube asks for a captcha or a "confirm you're not a bot" sign-in. */
    data object BotCheck : AppError
    /** YouTube changed something and the extractor needs an update. */
    data class ExtractionBroken(val message: String?) : AppError
    data object Network : AppError
    data class InvalidInput(val message: String) : AppError
}

/** Carries an [AppError] through APIs that need a Throwable, such as Paging's `LoadState.Error`. */
class AppException(val error: AppError) : Exception(error.toString())

/** Result type used from repositories up to ViewModels. */
sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Failure(val error: AppError) : Outcome<Nothing>
}
