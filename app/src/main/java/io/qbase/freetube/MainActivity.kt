package io.qbase.freetube

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.DisposableEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.data.extractor.YoutubeLinks
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.prefs.ThemeMode
import io.qbase.freetube.data.repository.DownloadRepository
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.navigation.LinkRequest
import io.qbase.freetube.ui.navigation.FreeTubeNavHost
import io.qbase.freetube.ui.theme.FreeTubeTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var playerConnection: PlayerConnection
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var downloads: DownloadRepository

    private var openDownloadsRequest by mutableIntStateOf(0)
    private var openLinkRequest by mutableStateOf<LinkRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity has already acted on its intent.
        if (savedInstanceState == null) handle(intent)
        setContent {
            val themeFlow = remember { settingsRepository.settings.map { it.theme } }
            val theme by themeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val dark = when (theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // System bar icons follow the app's theme, which can differ from the system's.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            val loggingFlow = remember { settingsRepository.settings.map { it.loggingEnabled } }
            val logging by loggingFlow.collectAsStateWithLifecycle(initialValue = null)
            FreeTubeTheme(darkTheme = dark) {
                FreeTubeNavHost(
                    playerConnection,
                    openDownloadsRequest = openDownloadsRequest,
                    openLinkRequest = openLinkRequest,
                    showLoggingTab = logging,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val text = when (intent?.action) {
            ACTION_OPEN_DOWNLOADS -> {
                openDownloadsRequest++
                return
            }
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        openLinkRequest = LinkRequest(YoutubeLinks.parseLink(text), (openLinkRequest?.seq ?: 0) + 1)
    }

    // The controller only lives while the UI is visible; playback continues in PlaybackService.
    override fun onStart() {
        super.onStart()
        playerConnection.connect()
        lifecycleScope.launch { downloads.rescheduleStranded() }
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
