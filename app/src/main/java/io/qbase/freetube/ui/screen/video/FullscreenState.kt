package io.qbase.freetube.ui.screen.video

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.qbase.freetube.ui.player.LocalFullscreen

/**
 * Full screen follows the device orientation: landscape shows only the player, with system bars hidden.
 * The full-screen button rotates the screen. Leaving the page restores normal orientation and bars.
 */
// Locking orientation is the point: full screen is landscape, leaving it returns to portrait.
@SuppressLint("SourceLockedOrientationActivity")
class FullscreenState internal constructor(private val activity: Activity?, val active: Boolean) {
    fun enter() {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun exit() {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
}

/** @param enabled false while this page's video isn't the one playing: then the page stays a normal page. */
@Composable
fun rememberFullscreen(enabled: Boolean): FullscreenState {
    val activity = LocalActivity.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val active = enabled && landscape
    val appFullscreen = LocalFullscreen.current

    LaunchedEffect(active) {
        appFullscreen.value = active
        activity?.window?.let { window ->
            val insets = WindowCompat.getInsetsController(window, window.decorView)
            if (active) {
                insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insets.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                insets.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    DisposableEffect(activity) {
        onDispose {
            appFullscreen.value = false
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let {
                WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    val state = remember(activity, active) { FullscreenState(activity, active) }
    BackHandler(enabled = active) { state.exit() }
    return state
}
