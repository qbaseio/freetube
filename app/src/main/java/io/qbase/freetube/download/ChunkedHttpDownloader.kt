package io.qbase.freetube.download

import io.qbase.freetube.core.network.USER_AGENT
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext

/** The stream URL was refused (HTTP 403/410): it expired, so resolve the video again (DESIGN.md §6.4). */
class UrlExpiredException(val code: Int) : IOException("HTTP $code")

/** The server answered, but not with what was asked for. Not retried as a connection failure. */
class DownloadHttpException(message: String) : IOException(message)

/**
 * Downloads a URL into a file with HTTP Range requests of [chunkBytes] (YouTube throttles long single requests).
 * Resumable: it continues from the file's current length, so the file on disk is the progress record.
 */
class ChunkedHttpDownloader(
    client: OkHttpClient,
    private val io: CoroutineDispatcher,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
    private val retryDelayMs: Long = 2_000,
) {
    // Downloads bypass the HTTP cache: they are large and written to their own files.
    private val client = client.newBuilder().cache(null).build()

    /**
     * Downloads [url] into [target], appending to what is already there.
     *
     * @param knownTotal the stream's size if the caller knows it (lets a finished file skip the network).
     * @param onProgress called with (bytes on disk, total) after each buffer; may suspend.
     * @return the total size.
     * @throws UrlExpiredException on HTTP 403/410.
     * @throws DownloadHttpException on an HTTP error or a malformed answer, after retrying server errors.
     * @throws IOException on connection failure, after retrying it a few times.
     */
    suspend fun download(
        url: String,
        target: File,
        knownTotal: Long? = null,
        onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Long = withContext(io) { fetch(url, target, knownTotal, onProgress) }

    /** Closes pooled idle connections: after a network change they can be dead and hang the next request. */
    fun dropIdleConnections() = client.connectionPool.evictAll()

    private suspend fun fetch(url: String, target: File, knownTotal: Long?, onProgress: suspend (Long, Long) -> Unit): Long {
        target.parentFile?.mkdirs()
        var total = knownTotal
        var serverErrors = 0
        var connectionErrors = 0
        while (true) {
            val done = target.length()
            if (total != null) {
                if (done == total) return total
                if (done > total) target.truncate()
            }
            val start = target.length()
            val end = start + chunkBytes - 1
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity")
                .build()

            val before = target.length()
            try {
                if (exchange(request, start, target, onProgress, total) { total = it }) return total ?: target.length()
                serverErrors = 0
            } catch (e: ServerError) {
                if (++serverErrors > MAX_SERVER_RETRIES) throw DownloadHttpException("HTTP ${e.code}")
                delay(retryDelayMs * serverErrors)
            } catch (e: IOException) {
                if (e is UrlExpiredException || e is DownloadHttpException) throw e
                // A dropped or dead connection (e.g. after a network switch): start fresh connections and retry.
                coroutineContext.ensureActive()
                dropIdleConnections()
                if (target.length() > before) connectionErrors = 0
                if (++connectionErrors > MAX_CONNECTION_RETRIES) throw e
                delay(retryDelayMs * connectionErrors)
            }
        }
    }

    private class ServerError(val code: Int) : Exception()

    /**
     * Sends one range request and stores the answer. Returns true when the download is complete.
     * Throws [ServerError] for a retryable 5xx/429 answer.
     */
    private suspend fun exchange(
        request: Request,
        start: Long,
        target: File,
        onProgress: suspend (Long, Long) -> Unit,
        total: Long?,
        setTotal: (Long?) -> Unit,
    ): Boolean = coroutineScope {
        val call = client.newCall(request)
        // Blocking socket reads don't notice cancellation, so a stalled connection (network lost) would hold a
        // pause or a job stop until the read timeout. Cancelling the call closes the socket and ends the read.
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        var size = total
        try {
            call.execute().use { response ->
                when (val code = response.code) {
                    403, 410 -> throw UrlExpiredException(code)
                    206 -> {
                        val range = parseContentRange(response.header("Content-Range"))
                            ?: throw DownloadHttpException("206 without a valid Content-Range")
                        if (range.first != start) throw DownloadHttpException("server sent bytes from ${range.first}, asked for $start")
                        size = range.total ?: size
                        append(target, response.body.byteStream(), size, onProgress)
                        false
                    }
                    200 -> {
                        // The server ignored the range and sends the whole file: start over.
                        target.truncate()
                        size = response.body.contentLength().takeIf { it >= 0 }
                        append(target, response.body.byteStream(), size, onProgress)
                        true
                    }
                    416 -> {
                        // Asked past the end: either the file is complete or it is longer than the stream.
                        size = parseContentRange(response.header("Content-Range"))?.total
                        val complete = size != null && size == start
                        if (!complete) target.truncate()
                        complete
                    }
                    else -> {
                        if (code in 500..599 || code == 429) throw ServerError(code)
                        throw DownloadHttpException("HTTP $code")
                    }
                }
            }
        } finally {
            watcher.cancel()
            setTotal(size)
        }
    }

    private suspend fun append(
        target: File,
        body: java.io.InputStream,
        total: Long?,
        onProgress: suspend (Long, Long) -> Unit,
    ) {
        FileOutputStream(target, true).use { out ->
            val buffer = ByteArray(BUFFER_BYTES)
            var written = target.length()
            while (true) {
                coroutineContext.ensureActive()
                val n = body.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                written += n
                onProgress(written, total ?: -1)
            }
        }
    }

    private fun File.truncate() {
        if (exists()) RandomAccessFile(this, "rw").use { it.setLength(0) }
    }

    internal data class ContentRange(val first: Long, val last: Long?, val total: Long?)

    internal companion object {
        const val DEFAULT_CHUNK_BYTES = 10L * 1024 * 1024
        const val BUFFER_BYTES = 64 * 1024
        const val MAX_SERVER_RETRIES = 3
        const val MAX_CONNECTION_RETRIES = 3

        /** `bytes 0-99/1234`, `bytes 0-99/*` or `bytes */1234`. */
        fun parseContentRange(header: String?): ContentRange? {
            val m = Regex("""bytes\s+(?:(\d+)-(\d+)|\*)/(\d+|\*)""").matchEntire(header?.trim() ?: return null) ?: return null
            val total = m.groupValues[3].toLongOrNull()
            val first = m.groupValues[1].toLongOrNull()
            return if (first == null) ContentRange(-1, null, total) else ContentRange(first, m.groupValues[2].toLong(), total)
        }
    }
}
