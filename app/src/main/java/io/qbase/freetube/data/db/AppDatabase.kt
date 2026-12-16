package io.qbase.freetube.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The app's single Room database. Schemas are exported to `app/schemas/`; commit them.
 * Every version bump needs a migration (or an AutoMigration) — never use destructive migration.
 */
@Database(
    entities = [SearchHistoryEntity::class, DownloadEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), // M4: downloads table
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        const val NAME = "freetube.db"
    }
}
