package io.qbase.freetube.ui.components

import androidx.annotation.StringRes
import io.qbase.freetube.R
import io.qbase.freetube.core.logging.LogLevel

/** A level's name, as the Logging tab's filter and the recording-level setting show it. */
@get:StringRes
val LogLevel.labelRes: Int
    get() = when (this) {
        LogLevel.VERBOSE -> R.string.logs_level_verbose
        LogLevel.DEBUG -> R.string.logs_level_debug
        LogLevel.INFO -> R.string.logs_level_info
        LogLevel.WARN -> R.string.logs_level_warn
        LogLevel.ERROR -> R.string.logs_level_error
        LogLevel.ASSERT -> R.string.logs_level_assert
    }
