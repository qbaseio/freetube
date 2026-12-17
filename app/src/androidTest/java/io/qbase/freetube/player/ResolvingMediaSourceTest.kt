package io.qbase.freetube.player

import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.AppException
import io.qbase.freetube.core.model.Outcome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The queue resolves each video only when the player prepares it (DESIGN.md §7.4), with a real ExoPlayer and a
 * fake resolver that serves short WAV files.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ResolvingMediaSourceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val thread = HandlerThread("player").apply { start() }
    private val handler = Handler(thread.looper)
    private val resolved: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private lateinit var wav: File
    private lateinit var player: ExoPlayer

    @Before
    fun setUp() {
        wav = File(context.cacheDir, "silence.wav").apply { writeBytes(silentWav(seconds = 120)) }
        val data = DefaultDataSource.Factory(context)
        val factory = FreeTubeMediaSourceFactory(data, data, data) { id ->
            resolved += id
            if (id.startsWith("bad")) {
                Outcome.Failure(AppError.Unavailable("removed"))
            } else {
                Outcome.Success(MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(wav)).build())
            }
        }
        player = onPlayer { ExoPlayer.Builder(context).setLooper(thread.looper).setMediaSourceFactory(factory).build() }
    }

    @After
    fun tearDown() {
        onPlayer { player.release() }
        thread.quitSafely()
        wav.delete()
    }

    @Test
    fun resolvesEachItemOnlyWhenTheQueueReachesIt() {
        // 2-minute items: ExoPlayer buffers about 50 s ahead, so it reaches into the next item only near the end.
        onPlayer { player.setMediaItems(listOf("a0000000000", "b0000000000", "c0000000000").map(::placeholder)) }
        Thread.sleep(300)
        assertTrue("nothing resolves before prepare", resolved.isEmpty())

        onPlayer { player.prepare() }
        waitUntil { player.playbackState == Player.STATE_READY }
        Thread.sleep(500)
        assertEquals(listOf("a0000000000"), resolved.toList())

        // Near the end of the first item the player buffers ahead into the second one, which resolves before it plays.
        onPlayer { player.seekTo(0, 110_000) }
        waitUntil { "b0000000000" in resolved }
        assertEquals(0, onPlayer { player.currentMediaItemIndex })
        assertFalse("the third item waits until the queue gets near it", "c0000000000" in resolved)

        onPlayer { player.seekTo(2, 0) }
        waitUntil { player.currentMediaItemIndex == 2 && player.playbackState == Player.STATE_READY }
        assertEquals(listOf("a0000000000", "b0000000000", "c0000000000"), resolved.toList())
    }

    @Test
    fun aVideoThatCannotBeResolvedFailsWithItsError() {
        onPlayer {
            player.setMediaItem(placeholder("bad00000000"))
            player.prepare()
        }
        waitUntil { player.playerError != null }
        val error: PlaybackException = onPlayer { player.playerError!! }
        val cause = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<AppException>().first()
        assertTrue(cause.error is AppError.Unavailable)
    }

    private fun placeholder(id: String) = MediaItem.Builder().setMediaId(id).setUri(MediaItems.videoUri(id)).build()

    private fun <T> onPlayer(block: () -> T): T {
        val result = AtomicReference<T>()
        val done = CountDownLatch(1)
        handler.post {
            result.set(block())
            done.countDown()
        }
        check(done.await(5, TimeUnit.SECONDS)) { "player thread blocked" }
        return result.get()
    }

    private fun waitUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!onPlayer(condition)) {
            check(System.currentTimeMillis() < end) { "timed out; resolved=$resolved" }
            Thread.sleep(50)
        }
    }

    /** 8 kHz 16-bit mono PCM silence. */
    private fun silentWav(seconds: Int): ByteArray {
        val rate = 8000
        val dataSize = rate * 2 * seconds
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataSize); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2)
            putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataSize)
        }.array()
        return header + ByteArray(dataSize)
    }
}
