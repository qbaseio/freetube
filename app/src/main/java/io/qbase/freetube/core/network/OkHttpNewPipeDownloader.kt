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

        client.newCall(okRequest).execute().use { response ->
            if (response.code == HTTP_TOO_MANY_REQUESTS) {
                throw ReCaptchaException("reCAPTCHA challenge requested", request.url())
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

    private companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        val METHODS_WITH_BODY = setOf("POST", "PUT", "PATCH")
    }
}
