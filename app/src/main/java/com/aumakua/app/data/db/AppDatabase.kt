package com.aumakua.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ArchiveEntity::class,
        DownloadTaskEntity::class,
        MonitoredPageEntity::class,
        ScheduleEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun archiveDao(): ArchiveDao
    abstract fun downloadDao(): DownloadDao
    abstract fun monitorDao(): MonitorDao
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE monitored_pages ADD COLUMN watchOptions TEXT NOT NULL DEFAULT 'posts,stories,highlights'")
                db.execSQL("ALTER TABLE monitored_pages ADD COLUMN instagramId TEXT")
                db.execSQL("ALTER TABLE monitored_pages ADD COLUMN profileSnapshot TEXT")
                db.execSQL("ALTER TABLE monitored_pages ADD COLUMN highlightSnapshot TEXT")
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN bytesPerSecond INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN etaSeconds INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN transferredBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN transferTotalBytes INTEGER NOT NULL DEFAULT -1")
            }
        }

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN activeMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN averageBytesPerSecond INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aumakua.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { instance = it }
            }
    }
}
