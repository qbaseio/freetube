package io.qbase.freetube.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.qbase.freetube.R
import io.qbase.freetube.core.model.AppError

@Composable
fun AppError.message(): String = when (this) {
    AppError.AgeRestricted -> stringResource(R.string.error_age_restricted)
    AppError.GeoBlocked -> stringResource(R.string.error_geo_blocked)
    is AppError.Unavailable -> stringResource(R.string.error_unavailable)
    AppError.BotCheck -> stringResource(R.string.error_bot_check)
    is AppError.ExtractionBroken -> stringResource(R.string.error_extraction_broken)
    AppError.Network -> stringResource(R.string.error_network)
    is AppError.InvalidInput -> stringResource(R.string.error_invalid_input)
}
