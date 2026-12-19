package io.qbase.freetube.core.network

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import javax.inject.Inject
import javax.inject.Singleton

/** The HTTP layer NewPipeExtractor uses for all its requests, backed by the app's shared OkHttp client. */
@Singleton
class OkHttpNewPipeDownloader @Inject constructor(
    private val client: OkHttpClient,
    private val botCheckCookies: BotCheckCookies,
) : Downloader() {

    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val data = request.dataToSend()
        val body = when {
            data != null -> data.toRequestBody()
            method in METHODS_WITH_BODY -> ByteArray(0).toRequestBody()
            else -> null
        }

        val okRequest = okhttp3.Request.Builder()
            .url(request.url())
            .method(method, body)
            .header("User-Agent", USER_AGENT)
            .apply {
                request.headers().forEach { (name, values) ->
                    removeHeader(name)
                    values.forEach { addHeader(name, it) }
                }
            }
            .build()
            .withBotCheckCookies()

        client.newCall(okRequest).execute().use { response ->
            if (response.code == HTTP_TOO_MANY_REQUESTS) {
                // YouTube redirects to Google's challenge page, which answers 429: keep its URL to show it.
                throw ReCaptchaException("reCAPTCHA challenge requested", BotCheck.challengeUrl(response.request.url.toString()))
            }
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body.string(),
                response.request.url.toString(),
            )
        }
    }

    /** Adds a solved bot check's cookies to requests to YouTube (DESIGN.md §5.3). */
    private fun okhttp3.Request.withBotCheckCookies(): okhttp3.Request {
        val solved = botCheckCookies.value ?: return this
        val cookies = BotCheck.cookieHeader(url.host, headers("Cookie").joinToString("; ").ifEmpty { null }, solved)
        return if (cookies == null) this else newBuilder().header("Cookie", cookies).build()
    }

    private companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        val METHODS_WITH_BODY = setOf("POST", "PUT", "PATCH")
    }
}
