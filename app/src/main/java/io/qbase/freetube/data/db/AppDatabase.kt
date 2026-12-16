package io.qbase.freetube.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The app's single Room database. Schemas are exported to `app/schemas/`; commit them.
 * Every version bump needs a migration (or an AutoMigration) — never use destructive migration.
 */
@Database(
    entities = [SearchHistoryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun searchHistoryDao(): SearchHistoryDao

    companion object {
        const val NAME = "freetube.db"
    }
}
