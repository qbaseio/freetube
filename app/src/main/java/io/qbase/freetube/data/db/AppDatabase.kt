package io.qbase.freetube.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The app's single Room database. Schemas are exported to `app/schemas/`; commit them.
 * Every version bump needs a migration (or an AutoMigration) — never use destructive migration.
 */
@Database(
    entities = [
        SearchHistoryEntity::class,
        DownloadEntity::class,
        SubscriptionEntity::class,
        FeedVideoEntity::class,
        HistoryEntity::class,
        LocalPlaylistEntity::class,
        LocalPlaylistItemEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), // M4: downloads table
        AutoMigration(from = 2, to = 3), // M5: library tables
        AutoMigration(from = 3, to = 4), // M9: downloads.playlist
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun downloadDao(): DownloadDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun feedDao(): FeedDao
    abstract fun historyDao(): HistoryDao
    abstract fun localPlaylistDao(): LocalPlaylistDao

    companion object {
        const val NAME = "freetube.db"
    }
}
