package io.qbase.freetube.ui.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.media3.common.Player
import io.qbase.freetube.R

private const val ACTION_PIP_PLAY_PAUSE = "io.qbase.freetube.action.PIP_PLAY_PAUSE"

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Whether the activity is in picture-in-picture mode. */
@Composable
fun rememberIsInPip(): Boolean {
    val activity = LocalContext.current.findActivity() ?: return false
    var inPip by remember { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/**
 * While [enabled] (the video page's video is playing), leaving the app (Home, gesture) shrinks it to
 * picture-in-picture (DESIGN.md §8). The PiP window gets a play/pause action. Playback itself stays in the
 * service, so closing the PiP window only leaves background playback.
 */
@Composable
fun PipEffect(
    enabled: Boolean,
    player: Player,
    isPlaying: Boolean,
    videoWidth: Int,
    videoHeight: Int,
    /** Where the player is on screen, so the window animates from it. */
    sourceRect: Rect?,
) {
    val activity = LocalContext.current.findActivity() ?: return
    val resources = LocalResources.current

    DisposableEffect(activity, player) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (player.isPlaying) player.pause() else player.play()
            }
        }
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter(ACTION_PIP_PLAY_PAUSE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { activity.unregisterReceiver(receiver) }
    }

    DisposableEffect(enabled, isPlaying, videoWidth, videoHeight, sourceRect) {
        val action = RemoteAction(
            Icon.createWithResource(activity, if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow),
            resources.getString(if (isPlaying) R.string.pip_pause else R.string.pip_play),
            resources.getString(if (isPlaying) R.string.pip_pause else R.string.pip_play),
            PendingIntent.getBroadcast(
                activity,
                0,
                Intent(ACTION_PIP_PLAY_PAUSE).setPackage(activity.packageName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        activity.setPictureInPictureParams(
            PictureInPictureParams.Builder()
                .setAutoEnterEnabled(enabled)
                .setSeamlessResizeEnabled(true)
                .setAspectRatio(pipAspectRatio(videoWidth, videoHeight))
                .setActions(listOf(action))
                .setSourceRectHint(sourceRect)
                .build(),
        )
        onDispose {
            if (enabled) activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
        }
    }
}

/** The video's aspect ratio, clamped to what PiP allows (between 1:2.39 and 2.39:1); 16:9 if unknown. */
internal fun pipAspectRatio(width: Int, height: Int): Rational {
    if (width <= 0 || height <= 0) return Rational(16, 9)
    val ratio = width.toDouble() / height
    return when {
        ratio > 2.39 -> Rational(239, 100)
        ratio < 1 / 2.39 -> Rational(100, 239)
        else -> Rational(width, height)
    }
}
