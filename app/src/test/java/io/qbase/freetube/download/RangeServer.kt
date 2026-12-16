package io.qbase.freetube.download

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A MockWebServer that serves byte arrays by path and honours Range requests, like googlevideo.com. */
class RangeServer : AutoCloseable {
    val server = MockWebServer()
    val files = Collections.synchronizedMap(mutableMapOf<String, ByteArray>())
    /** Paths answered with this status code instead of the file. */
    val statusOverride = Collections.synchronizedMap(mutableMapOf<String, Int>())
    /** Ranges requested, as "path start-end". */
    val requests = Collections.synchronizedList(mutableListOf<String>())
    /** Answer ranged requests with the whole file (200), as a server without Range support would. */
    @Volatile var ignoreRanges = false
    /** The next this-many ranged answers close the connection after their headers, as a dropped network would. */
    val dropConnections = AtomicInteger(0)
    /** Ranged answers send their headers, then stall, as a connection does when the network disappears. */
    @Volatile var stallBodies = false

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val range = request.headers["Range"]
                requests += "$path ${range?.removePrefix("bytes=")}"
                statusOverride[path]?.let { return MockResponse.Builder().code(it).build() }
                val data = files[path] ?: return MockResponse.Builder().code(404).build()
                if (range == null || ignoreRanges) return MockResponse.Builder().code(200).body(Buffer().write(data)).build()
                val (startText, endText) = range.removePrefix("bytes=").split('-')
                val start = startText.toInt()
                if (start >= data.size) {
                    return MockResponse.Builder().code(416).addHeader("Content-Range", "bytes */${data.size}").build()
                }
                val end = minOf(endText.toIntOrNull() ?: (data.size - 1), data.size - 1)
                val drop = dropConnections.getAndUpdate { maxOf(0, it - 1) } > 0
                return MockResponse.Builder()
                    .apply { if (drop) onResponseBody(SocketEffect.CloseSocket()) }
                    .apply { if (stallBodies) bodyDelay(1, TimeUnit.HOURS) }
                    .code(206)
                    .addHeader("Content-Range", "bytes $start-$end/${data.size}")
                    .body(Buffer().write(data, start, end - start + 1))
                    .build()
            }
        }
        server.start()
    }

    fun url(path: String) = server.url(path).toString()

    override fun close() = server.close()
}
