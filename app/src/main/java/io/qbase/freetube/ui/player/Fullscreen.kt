package io.qbase.freetube.ui.player

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf

/**
 * True while a video page shows its player full screen; the app frame hides the bottom
 * navigation and the mini player then. Provided by FreeTubeNavHost.
 */
val LocalFullscreen = compositionLocalOf<MutableState<Boolean>> { mutableStateOf(false) }
