package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.data.extractor.toAppError
import kotlin.coroutines.cancellation.CancellationException

/** Runs an extractor call and maps any failure to [Outcome.Failure]. */
internal suspend fun <T> outcomeOf(block: suspend () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Outcome.Failure(e.toAppError())
}
