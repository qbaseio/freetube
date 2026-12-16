package io.qbase.freetube

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.navigation.FreeTubeNavHost
import io.qbase.freetube.ui.theme.FreeTubeTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var playerConnection: PlayerConnection

    private var openDownloadsRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent {
            FreeTubeTheme {
                FreeTubeNavHost(playerConnection, openDownloadsRequest = openDownloadsRequest)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_DOWNLOADS) openDownloadsRequest++
    }

    // The controller only lives while the UI is visible; playback continues in PlaybackService.
    override fun onStart() {
        super.onStart()
        playerConnection.connect()
    }

    override fun onStop() {
        playerConnection.release()
        super.onStop()
    }

    companion object {
        /** Opens the Downloads tab; used by download notifications. */
        const val ACTION_OPEN_DOWNLOADS = "io.qbase.freetube.action.OPEN_DOWNLOADS"
    }
}
