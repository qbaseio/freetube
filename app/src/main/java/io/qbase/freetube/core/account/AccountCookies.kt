package io.qbase.freetube.core.account

import io.qbase.freetube.core.network.BotCheck
import java.security.MessageDigest

/** Pure helpers for the optional YouTube sign-in's cookies (DESIGN.md §5.3, signed-in fallback). */
object AccountCookies {
    const val ORIGIN = "https://www.youtube.com"

    /** The cookie that carries each `Authorization` scheme YouTube's web clients send when signed in. */
    private val HASH_SCHEMES = listOf(
        "SAPISID" to "SAPISIDHASH",
        "__Secure-1PAPISID" to "SAPISID1PHASH",
        "__Secure-3PAPISID" to "SAPISID3PHASH",
    )

    /**
     * The youtube.com cookies to keep after sign-in, from the WebView's jar (as `CookieManager.getCookie` gives
     * them), or null if they hold no login: a login always sets `SAPISID` or `__Secure-3PAPISID`.
     */
    fun fromJar(jarCookies: String?): String? =
        BotCheck.mergeCookies(jarCookies, null)?.takeIf { sapisid(parse(it)) != null }

    /**
     * The `Authorization` header for a signed-in request from [origin] at [nowSec], or null if [cookies] hold
     * no login. YouTube's own web client sends one hash per API-SID cookie it has, separated by spaces.
     */
    fun authorization(cookies: String, origin: String, nowSec: Long): String? {
        val byName = parse(cookies)
        val sapisid = sapisid(byName) ?: return null
        return HASH_SCHEMES.mapNotNull { (cookie, scheme) ->
            val value = if (cookie == "SAPISID") sapisid else byName[cookie] ?: return@mapNotNull null
            "$scheme ${hash(value, origin, nowSec)}"
        }.joinToString(" ")
    }

    /** `<ts>_<sha1("<ts> <sapisid> <origin>")>`, the value of a `SAPISIDHASH`. */
    fun hash(sapisid: String, origin: String, nowSec: Long): String {
        val digest = MessageDigest.getInstance("SHA-1").digest("$nowSec $sapisid $origin".toByteArray())
        return "${nowSec}_" + digest.joinToString("") { "%02x".format(it) }
    }

    // A login sets SAPISID; YouTube's web client falls back to the third-party copy without it.
    private fun sapisid(byName: Map<String, String>): String? = byName["SAPISID"] ?: byName["__Secure-3PAPISID"]

    private fun parse(cookies: String): Map<String, String> =
        cookies.split(';').map(String::trim).filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
}
