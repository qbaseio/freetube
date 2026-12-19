package io.qbase.freetube.ui.account

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Pure rules for the optional YouTube sign-in WebView (DESIGN.md §5.3, signed-in fallback). */
object SignIn {
    /** YouTube's own mobile-web sign-in link: Google's sign-in, then back to YouTube with the login cookies. */
    const val START_URL = "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true" +
        "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Dm%26hl%3Den" +
        "%26next%3Dhttps%253A%252F%252Fm.youtube.com%252F&hl=en"

    /** The jar URL whose cookies are the YouTube login. */
    const val COOKIE_URL = "https://www.youtube.com/"

    /** True for a page the sign-in WebView may open: https on Google or YouTube only. */
    fun isAllowedUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && (isYoutube(parsed.host) || isGoogle(parsed.host))
    }

    /** True once the WebView is back on YouTube after Google's sign-in, where the login cookies are set. */
    fun isBackOnYoutube(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && isYoutube(parsed.host) && !parsed.encodedPath.startsWith("/signin")
    }

    /**
     * The WebView's User-Agent as plain Chrome's: Google refuses sign-in in WebViews it recognizes ("This browser
     * or app may not be secure"), and the `; wv` token and `Version/4.0` are how it tells them apart.
     */
    fun browserUserAgent(webViewUserAgent: String): String =
        webViewUserAgent.replace("; wv)", ")").replace(Regex("""\s*Version/\d+(\.\d+)*"""), "")

    private fun isYoutube(host: String) = host == "youtube.com" || host.endsWith(".youtube.com")

    /** google.com and its subdomains, and Google's country domains (google.de, google.co.uk, google.com.vn). */
    private fun isGoogle(host: String) = GOOGLE_HOST.matches(host)

    private val GOOGLE_HOST = Regex("""([a-z0-9-]+\.)*google\.(com|[a-z]{2}|co\.[a-z]{2}|com\.[a-z]{2})""")
}
