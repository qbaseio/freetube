package io.qbase.freetube.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cookies from a solved reCAPTCHA (DESIGN.md §5.3). `BotCheckActivity` sets them; [OkHttpNewPipeDownloader]
 * sends them with every request to YouTube, so YouTube lets the extractor through again. Kept in memory only:
 * after a restart the user solves the check again if YouTube still asks.
 */
@Singleton
class BotCheckCookies @Inject constructor() {
    @Volatile var value: String? = null
}

/** Pure helpers for YouTube's reCAPTCHA bot check (`google.com/sorry/…`). */
object BotCheck {
    /** Loaded when the challenge page is unknown: from a flagged network, YouTube redirects it to the challenge. */
    const val FALLBACK_URL = "https://www.youtube.com/"

    private const val EXEMPTION = "GOOGLE_ABUSE_EXEMPTION="

    /** True for Google's challenge page ("Our systems have detected unusual traffic"). */
    fun isChallengePage(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return isGoogleOrYoutube(parsed.host) && parsed.encodedPath.startsWith("/sorry/")
    }

    /**
     * The page to show the user for a bot check: [url] if it is the challenge page, else [FALLBACK_URL].
     * Also guards what the WebView loads: only an https challenge page passes through.
     */
    fun challengeUrl(url: String?): String =
        url?.takeIf { it.startsWith("https://") && isChallengePage(it) } ?: FALLBACK_URL

    /**
     * The cookies to keep once the WebView has left the challenge page for [url], or null if the check gave no
     * exemption. Google passes the exemption in the `google_abuse` query parameter or sets it as a cookie;
     * [jarCookies] (as `CookieManager.getCookie` gives them) are kept along with it, since YouTube can want
     * its other cookies with the exemption (as NewPipe found).
     */
    fun solvedCookies(jarCookies: String?, url: String): String? {
        val fromUrl = url.toHttpUrlOrNull()?.queryParameter("google_abuse")
            ?.substringBefore(';')?.trim()?.takeIf { it.startsWith(EXEMPTION) }
        if (fromUrl == null && jarCookies?.contains(EXEMPTION) != true) return null
        return mergeCookies(fromUrl, jarCookies)
    }

    /**
     * The Cookie header for a request to [host] that already sets [requestCookies] (or null): the solved check's
     * [solved] cookies are added for YouTube hosts only. A cookie the request sets itself wins over a solved one.
     */
    fun cookieHeader(host: String, requestCookies: String?, solved: String?): String? =
        if (solved == null || !isYoutube(host)) requestCookies else mergeCookies(requestCookies, solved)

    /** Joins cookie strings; on a name in both, the cookie from [first] wins. */
    fun mergeCookies(first: String?, second: String?): String? {
        val byName = LinkedHashMap<String, String>()
        listOfNotNull(first, second).forEach { header ->
            header.split(';').map(String::trim).filter { '=' in it }.forEach { cookie ->
                byName.putIfAbsent(cookie.substringBefore('='), cookie)
            }
        }
        return byName.values.joinToString("; ").ifEmpty { null }
    }

    private fun isYoutube(host: String) = host == "youtube.com" || host.endsWith(".youtube.com")

    private fun isGoogleOrYoutube(host: String) = isYoutube(host) || GOOGLE_HOST.matches(host)

    /** google.com and Google's country domains (google.de, google.co.uk, google.com.vn), with or without www. */
    private val GOOGLE_HOST = Regex("""(www\.)?google\.(com|[a-z]{2}|co\.[a-z]{2}|com\.[a-z]{2})""")
}
