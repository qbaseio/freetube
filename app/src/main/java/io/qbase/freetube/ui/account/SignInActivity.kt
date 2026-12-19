package io.qbase.freetube.ui.account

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
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.R
import io.qbase.freetube.core.account.AccountCookies
import io.qbase.freetube.core.account.AccountStore
import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.prefs.ThemeMode
import io.qbase.freetube.ui.theme.FreeTubeTheme
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Google sign-in for YouTube in a WebView (DESIGN.md §5.3, signed-in fallback). Back on YouTube with a login,
 * the youtube.com cookies go to [AccountStore] (encrypted) and the activity returns [Activity.RESULT_OK].
 * The WebView only opens Google and YouTube pages ([SignIn.isAllowedUrl]), and its own cookies and storage
 * are cleared on finish: the app keeps only the encrypted copy.
 */
@AndroidEntryPoint
class SignInActivity : ComponentActivity() {

    @Inject lateinit var accountStore: AccountStore
    @Inject lateinit var settingsRepository: SettingsRepository

    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Start from an empty jar: a login left from an earlier attempt must not be picked up as this one.
        CookieManager.getInstance().removeAllCookies(null)
        setContent {
            val themeFlow = remember { settingsRepository.settings.map { it.theme } }
            val theme by themeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val dark = when (theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            FreeTubeTheme(darkTheme = dark) { SignInContent() }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SignInContent() {
        var loading by remember { mutableStateOf(true) }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.sign_in_title)) },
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
                    factory = { context -> signInWebView(context) { loading = it } },
                    onRelease = WebView::destroy,
                    modifier = Modifier.fillMaxSize(),
                )
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled") // Google's sign-in needs JavaScript; only Google and YouTube pages load.
    private fun signInWebView(context: Context, onLoading: (Boolean) -> Unit) =
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = SignIn.browserUserAgent(settings.userAgentString)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    val url = request.url.toString()
                    if (!SignIn.isAllowedUrl(url)) {
                        appLog.info("Sign-in: blocked a page outside Google and YouTube (${request.url.host})")
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = onLoading(true)

                override fun onPageFinished(view: WebView, url: String) {
                    onLoading(false)
                    onNavigated(url)
                }
            }
            loadUrl(SignIn.START_URL)
        }

    private fun onNavigated(url: String) {
        if (done || !SignIn.isBackOnYoutube(url)) return
        val cookies = AccountCookies.fromJar(CookieManager.getInstance().getCookie(SignIn.COOKIE_URL)) ?: return
        done = true
        lifecycleScope.launch {
            accountStore.save(cookies)
            appLog.info("Sign-in: YouTube login saved")
            setResult(RESULT_OK)
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
    }

    /** Launches the sign-in; the result is true once a YouTube login is stored. */
    class Contract : ActivityResultContract<Unit, Boolean>() {
        override fun createIntent(context: Context, input: Unit) = Intent(context, SignInActivity::class.java)

        override fun parseResult(resultCode: Int, intent: Intent?) = resultCode == Activity.RESULT_OK
    }
}
