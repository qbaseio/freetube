package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.account.AccountCookies
import io.qbase.freetube.core.account.AccountStore
import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.core.logging.redactStreamUrls
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import javax.inject.Inject

/**
 * TEMPORARY spike for the signed-in fallback (plan step 0), reached only from the debug screen: for each
 * candidate Innertube client, asks YouTube's player for [probe]'s video without and with the stored login,
 * and reports what came back (status, how formats are delivered, whether one audio stream can be fetched).
 * Reports carry no cookies and no stream URLs. Remove once `SignedInPlayer` exists.
 */
class SignedInProbe @Inject constructor(
    private val client: OkHttpClient,
    private val accountStore: AccountStore,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private class ProbeClient(val name: String, val id: Int, val version: () -> String, val userAgent: String)

    private val clients = listOf(
        ProbeClient("TVHTML5", 7, { "7.20250923.13.00" }, TV_UA),
        ProbeClient("WEB", 1, { runCatching { YoutubeParsingHelper.getClientVersion() }.getOrDefault(WEB_VERSION) }, WEB_UA),
        ProbeClient("MWEB", 2, { "2.20250925.01.00" }, MWEB_UA),
    )

    /** One line per client and mode; also logged under `FreeTube`. */
    suspend fun probe(videoId: String): List<String> = withContext(io) {
        val cookies = accountStore.cookies()
        val sts = runCatching { YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId) }
        val lines = mutableListOf(
            "Login stored: ${cookies != null} · signatureTimestamp: " +
                sts.fold({ it.toString() }, { "failed (${it.javaClass.simpleName})" }),
        )
        for (c in clients) {
            lines += c.name + " anonymous: " + report(c, videoId, sts.getOrNull(), cookies = null)
            if (cookies != null) lines += c.name + " signed in: " + report(c, videoId, sts.getOrNull(), cookies)
        }
        lines.map(::redactStreamUrls).onEach { appLog.info("Signed-in probe: $it") }
    }

    private fun report(c: ProbeClient, videoId: String, sts: Int?, cookies: String?): String = try {
        val json = playerResponse(c, videoId, sts, cookies)
        val playability = json["playabilityStatus"]?.jsonObject
        val status = playability?.get("status")?.jsonPrimitive?.content
        val reason = playability?.get("reason")?.jsonPrimitive?.content
        val streaming = json["streamingData"]?.jsonObject
        val adaptive = streaming?.get("adaptiveFormats")?.jsonArray.orEmpty().map { it.jsonObject }
        val muxed = streaming?.get("formats")?.jsonArray.orEmpty()
        val withUrl = adaptive.count { "url" in it }
        val withCipher = adaptive.count { "signatureCipher" in it }
        val loggedIn = json["responseContext"]?.jsonObject?.get("mainAppWebResponseContext")?.jsonObject
            ?.get("loggedOut")?.jsonPrimitive?.booleanOrNull?.not()
        buildString {
            append(status)
            reason?.let { append(" (").append(it.take(80)).append(')') }
            loggedIn?.let { append(" · loggedIn ").append(it) }
            append(" · adaptive ${adaptive.size} (url $withUrl, cipher $withCipher) · muxed ${muxed.size}")
            append(" · SABR ").append(streaming?.get("serverAbrStreamingUrl") != null)
            append(" · HLS ").append(streaming?.get("hlsManifestUrl") != null)
            if (cookies != null && adaptive.isNotEmpty()) append(" · audio fetch ").append(fetchTest(c, videoId, adaptive))
        }
    } catch (e: Exception) {
        "error ${e.javaClass.simpleName}: ${e.message?.take(120)}"
    }

    private fun playerResponse(c: ProbeClient, videoId: String, sts: Int?, cookies: String?): JsonObject {
        val version = c.version()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", c.name)
                    put("clientVersion", version)
                    put("hl", "en")
                    put("gl", "US")
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            if (sts != null) {
                putJsonObject("playbackContext") {
                    putJsonObject("contentPlaybackContext") { put("signatureTimestamp", sts) }
                }
            }
        }.toString()
        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("User-Agent", c.userAgent)
            .header("Origin", AccountCookies.ORIGIN)
            .header("X-Origin", AccountCookies.ORIGIN)
            .header("Referer", "${AccountCookies.ORIGIN}/")
            .header("X-YouTube-Client-Name", c.id.toString())
            .header("X-YouTube-Client-Version", version)
            .apply {
                if (cookies != null) {
                    header("Cookie", cookies)
                    header("X-Goog-AuthUser", "0")
                    AccountCookies.authorization(cookies, AccountCookies.ORIGIN, System.currentTimeMillis() / 1000)
                        ?.let { header("Authorization", it) }
                }
            }
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return Json.parseToJsonElement(text).jsonObject
        }
    }

    /** Fetches the first KB of the first audio format, with the client's User-Agent: "HTTP 206" means playable. */
    private fun fetchTest(c: ProbeClient, videoId: String, adaptive: List<JsonObject>): String = try {
        val format = adaptive.firstOrNull { it["mimeType"]?.jsonPrimitive?.content?.startsWith("audio/") == true }
            ?: return "no audio format"
        val direct = format["url"]?.jsonPrimitive?.content ?: run {
            val cipher = "https://x/?" + format["signatureCipher"]!!.jsonPrimitive.content
            val params = cipher.toHttpUrl()
            val sig = YoutubeJavaScriptPlayerManager.deobfuscateSignature(videoId, params.queryParameter("s")!!)
            params.queryParameter("url")!!.toHttpUrl().newBuilder()
                .addQueryParameter(params.queryParameter("sp") ?: "signature", sig).build().toString()
        }
        val url = YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, direct)
        val request = Request.Builder().url(url).header("User-Agent", c.userAgent).header("Range", "bytes=0-1023").build()
        client.newCall(request).execute().use { "HTTP ${it.code}" }
    } catch (e: Exception) {
        "failed (${e.javaClass.simpleName}: ${e.message?.take(80)})"
    }

    private companion object {
        const val WEB_VERSION = "2.20260805.01.00"
        const val TV_UA = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold (unlike Gecko), " +
            "Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)"
        const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/140.0.0.0 Safari/537.36"
        const val MWEB_UA = "Mozilla/5.0 (iPad; CPU OS 16_7_10 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1"
    }
}
