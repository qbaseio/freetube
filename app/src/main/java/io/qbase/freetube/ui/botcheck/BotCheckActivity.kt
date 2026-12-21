package io.qbase.freetube.ui.botcheck

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.R
import io.qbase.freetube.core.network.BotCheck
import io.qbase.freetube.core.network.BotCheckCookies
import io.qbase.freetube.core.network.USER_AGENT
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.prefs.ThemeMode
import io.qbase.freetube.ui.theme.FreeTubeTheme
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Shows YouTube's reCAPTCHA bot check in a WebView (DESIGN.md §5.3). Once the page leaves Google's challenge,
 * the exemption cookies go to [BotCheckCookies] and the activity returns [Activity.RESULT_OK], so the caller
 * retries. The WebView's own cookies are cleared on finish: the app keeps only the exemption.
 */
@AndroidEntryPoint
class BotCheckActivity : ComponentActivity() {

    @Inject lateinit var botCheckCookies: BotCheckCookies
    @Inject lateinit var settingsRepository: SettingsRepository

    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val startUrl = BotCheck.challengeUrl(intent.getStringExtra(EXTRA_URL))
        setContent {
            val themeFlow = remember { settingsRepository.settings.map { it.theme } }
            val theme by themeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val dark = when (theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            FreeTubeTheme(darkTheme = dark) { BotCheckContent(startUrl) }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun BotCheckContent(startUrl: String) {
        var loading by remember { mutableStateOf(true) }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.bot_check_title)) },
                    navigationIcon = {
                        IconButton(onClick = ::finish) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                AndroidView(
                    factory = { context -> challengeWebView(context, startUrl) { loading = it } },
                    onRelease = WebView::destroy,
                    modifier = Modifier.fillMaxSize(),
                )
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled") // reCAPTCHA needs JavaScript; only Google's challenge page is loaded.
    private fun challengeWebView(context: Context, startUrl: String, onLoading: (Boolean) -> Unit) =
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // The exemption is tied to the client that asked for it: use the extractor's User-Agent.
            settings.userAgentString = USER_AGENT
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.isForMainFrame) onNavigated(request.url.toString())
                    return false
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = onLoading(true)

                override fun onPageFinished(view: WebView, url: String) {
                    onLoading(false)
                    onNavigated(url)
                }
            }
            loadUrl(startUrl)
        }

    /** Called for each page the WebView opens; leaving the challenge page means the check is over. */
    private fun onNavigated(url: String) {
        if (done || BotCheck.isChallengePage(url) || url == "about:blank") return
        done = true
        val jar = CookieManager.getInstance()
        val jarCookies = BotCheck.mergeCookies(jar.getCookie(url), jar.getCookie(BotCheck.FALLBACK_URL))
        BotCheck.solvedCookies(jarCookies, url)?.let { botCheckCookies.value = it }
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
    }

    /** Launches the check for a bot-check error's challenge URL; the result is true once it is passed. */
    class Solve : ActivityResultContract<String, Boolean>() {
        override fun createIntent(context: Context, input: String) =
            Intent(context, BotCheckActivity::class.java).putExtra(EXTRA_URL, input)

        override fun parseResult(resultCode: Int, intent: Intent?) = resultCode == Activity.RESULT_OK
    }

    private companion object {
        const val EXTRA_URL = "url"
    }
}
