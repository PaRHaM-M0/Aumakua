package com.aumakua.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.data.db.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    @Test fun upgradeFromV1PreservesDataAndValidatesRoomSchema() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "migration-device-test.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("""CREATE TABLE archive (
                id TEXT NOT NULL PRIMARY KEY, shortcode TEXT, url TEXT NOT NULL, type TEXT NOT NULL,
                caption TEXT, takenAt INTEGER, receivedAt INTEGER NOT NULL, pageUsername TEXT NOT NULL,
                pageUrl TEXT NOT NULL, likeCount INTEGER, commentCount INTEGER, viewCount INTEGER,
                location TEXT, taggedUsers TEXT NOT NULL, hashtags TEXT NOT NULL, itemCount INTEGER NOT NULL,
                thumbUrl TEXT, localPaths TEXT NOT NULL)""")
            db.execSQL("""CREATE TABLE download_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, source TEXT NOT NULL,
                kind TEXT NOT NULL, state TEXT NOT NULL, progress INTEGER NOT NULL, totalItems INTEGER NOT NULL,
                doneItems INTEGER NOT NULL, errorKey TEXT, errorDetail TEXT, outputPath TEXT,
                createdAt INTEGER NOT NULL, finishedAt INTEGER, payload TEXT, mode TEXT NOT NULL)""")
            db.execSQL("""CREATE TABLE monitored_pages (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, username TEXT NOT NULL, displayName TEXT NOT NULL,
                profileUrl TEXT NOT NULL, avatarUrl TEXT, active INTEGER NOT NULL, behavior TEXT NOT NULL,
                baselineMediaId TEXT, baselineStoryIds TEXT NOT NULL, baselineHighlightIds TEXT NOT NULL,
                lastCheckedAt INTEGER, lastNewCount INTEGER NOT NULL, lastErrorKey TEXT, addedAt INTEGER NOT NULL)""")
            db.execSQL("""CREATE TABLE schedules (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, hour INTEGER NOT NULL,
                minute INTEGER NOT NULL, daysMask INTEGER NOT NULL, behavior TEXT NOT NULL, targetPageId INTEGER,
                enabled INTEGER NOT NULL, lastRunAt INTEGER, createdAt INTEGER NOT NULL)""")
            db.execSQL("""INSERT INTO monitored_pages (id, username, displayName, profileUrl, active, behavior,
                baselineMediaId, baselineStoryIds, baselineHighlightIds, lastNewCount, addedAt)
                VALUES (1, 'existing', 'Existing', 'https://www.instagram.com/existing/', 1, 'NOTIFY',
                '123', '[]', '[]', 0, 1000)""")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
        try {
            val page = db.monitorDao().getById(1)!!
            assertEquals("existing", page.username)
            assertEquals("123", page.baselineMediaId)
            assertEquals("posts,stories,highlights", page.watchOptions)
            assertNull(page.instagramId)
            assertNull(page.profileSnapshot)
            assertEquals(4, db.openHelper.readableDatabase.version)
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
