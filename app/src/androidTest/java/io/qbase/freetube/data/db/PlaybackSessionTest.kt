package io.qbase.freetube.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.repository.PlaybackSessionRepository
import io.qbase.freetube.data.repository.SavedItem
import io.qbase.freetube.data.repository.SavedSession
import io.qbase.freetube.data.repository.SavedState
import io.qbase.freetube.player.PlaylistContext
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The saved playback session on a real (in-memory) SQLite database. */
@RunWith(AndroidJUnit4::class)
class PlaybackSessionTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        AppDatabase::class.java,
    ).build()
    private val sessions = PlaybackSessionRepository(db.playbackSessionDao())

    @After
    fun tearDown() = db.close()

    private fun item(id: String, file: String? = null) = SavedItem(
        VideoSummary(
            id = id, title = "t-$id", channelName = "c", channelUrl = "C", thumbnailUrl = null, durationSec = 60,
            viewCount = null, uploadedText = null, uploadedAtEpochMs = null, isLive = false,
        ),
        file,
    )

    @Test
    fun keepsQueueOrderFilesAndPlaylist() = runTest {
        val session = SavedSession(
            listOf(item("b"), item("a", "content://file"), item("b")),
            SavedState(1, 5_000, repeatMode = 2, shuffle = true, playlist = PlaylistContext("p", "u", "url", 12)),
        )
        sessions.save(session)
        assertEquals(session, sessions.load())
    }

    @Test
    fun replacesAndClears() = runTest {
        sessions.save(SavedSession(listOf(item("a"), item("b")), SavedState(1, 5_000)))
        val shorter = SavedSession(listOf(item("c")), SavedState(0, 0))
        sessions.save(shorter)
        assertEquals(shorter, sessions.load())
        sessions.saveState(SavedState(0, 9_000))
        assertEquals(9_000L, sessions.load()?.state?.positionMs)
        sessions.clear()
        assertNull(sessions.load())
    }
}
