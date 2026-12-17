package io.qbase.freetube.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/**
 * The sleep timer (DESIGN.md §7.5). It runs in [PlaybackService], so it fires with the screen off; the service
 * publishes its state in the session extras, and controllers set it with [COMMAND].
 */
sealed interface SleepTimer {
    data object Off : SleepTimer

    /** Pauses at [endsAtEpochMs]. */
    data class At(val endsAtEpochMs: Long) : SleepTimer

    /** Pauses when the current video ends. */
    data object EndOfVideo : SleepTimer

    companion object {
        const val ACTION = "io.qbase.freetube.SLEEP_TIMER"
        val COMMAND = SessionCommand(ACTION, Bundle.EMPTY)

        /** Command argument: minutes from now, [END_OF_VIDEO], or 0 to cancel. */
        const val ARG_MINUTES = "minutes"
        const val END_OF_VIDEO = -1

        private const val EXTRA_ENDS_AT = "sleepTimerEndsAt"
        private const val EXTRA_END_OF_VIDEO = "sleepTimerEndOfVideo"

        fun fromExtras(extras: Bundle): SleepTimer = when {
            extras.getBoolean(EXTRA_END_OF_VIDEO) -> EndOfVideo
            extras.containsKey(EXTRA_ENDS_AT) -> At(extras.getLong(EXTRA_ENDS_AT))
            else -> Off
        }

        fun args(minutes: Int) = Bundle().apply { putInt(ARG_MINUTES, minutes) }
    }

    fun toExtras(): Bundle = Bundle().apply {
        when (this@SleepTimer) {
            Off -> Unit
            is At -> putLong(EXTRA_ENDS_AT, endsAtEpochMs)
            EndOfVideo -> putBoolean(EXTRA_END_OF_VIDEO, true)
        }
    }
}
