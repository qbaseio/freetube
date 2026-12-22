package io.qbase.freetube.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every schema version upgrades to the current one without losing data (schemas in app/schemas/). */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migratesFromVersion1KeepingSearchHistory() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL("INSERT INTO search_history (`query`, last_used_at) VALUES ('kotlin', 1)")
        }
        helper.runMigrationsAndValidate(DB, LATEST, true).use { db ->
            db.query("SELECT COUNT(*) FROM search_history").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun migratesFromVersion2KeepingDownloads() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL(
                "INSERT INTO downloads (video_id, title, channel, kind, spec_json, status, video_bytes_done, " +
                    "audio_bytes_done, process_progress, created_at, updated_at) " +
                    "VALUES ('id', 't', 'c', 'VIDEO', '{}', 'COMPLETED', 0, 0, 1, 1, 1)",
            )
        }
        helper.runMigrationsAndValidate(DB, LATEST, true).use { db ->
            db.query("SELECT COUNT(*) FROM downloads").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun migratesFromVersion3ToUnsortedDownloads() {
        helper.createDatabase(DB, 3).use { db ->
            db.execSQL(
                "INSERT INTO downloads (video_id, title, channel, kind, spec_json, status, video_bytes_done, " +
                    "audio_bytes_done, process_progress, retry_count, created_at, updated_at) " +
                    "VALUES ('id', 't', 'c', 'AUDIO', '{}', 'COMPLETED', 0, 0, 1, 0, 1, 1)",
            )
        }
        helper.runMigrationsAndValidate(DB, LATEST, true).use { db ->
            db.query("SELECT playlist FROM downloads").use { c ->
                c.moveToFirst()
                assertTrue(c.isNull(0)) // existing downloads are Unsorted
            }
        }
    }

    @Test
    fun migratesFromVersion4KeepingHistory() {
        helper.createDatabase(DB, 4).use { db ->
            db.execSQL(
                "INSERT INTO watch_history (id, v_video_id, v_title, v_channel_name, v_is_live, v_is_short, position_ms, watched_at) " +
                    "VALUES ('id', 'id', 't', 'c', 0, 0, 1234, 1)",
            )
        }
        helper.runMigrationsAndValidate(DB, LATEST, true).use { db ->
            db.query("SELECT position_ms FROM watch_history").use { c ->
                c.moveToFirst()
                assertEquals(1234, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM playback_queue").use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
        }
    }

    private companion object {
        const val DB = "migration-test"
        const val LATEST = 5
    }
}
