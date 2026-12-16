package io.qbase.freetube

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.navigation.FreeTubeNavHost
import io.qbase.freetube.ui.theme.FreeTubeTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var playerConnection: PlayerConnection

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FreeTubeTheme {
                FreeTubeNavHost(playerConnection)
            }
        }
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
}
