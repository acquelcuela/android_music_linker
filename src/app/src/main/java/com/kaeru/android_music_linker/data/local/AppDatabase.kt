package com.kaeru.android_music_linker.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import com.kaeru.android_music_linker.data.local.dao.ArtistDao
import com.kaeru.android_music_linker.data.local.dao.ReleaseDao
import com.kaeru.android_music_linker.data.local.dao.StreamingLinkDao
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Artist::class, Release::class, StreamingLink::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun artistDao(): ArtistDao
    abstract fun releaseDao(): ReleaseDao
    abstract fun streamingLinkDao(): StreamingLinkDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "music_linker.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE artists ADD COLUMN vocalKey TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE releases ADD COLUMN status TEXT NOT NULL DEFAULT 'none'")
                db.execSQL("UPDATE releases SET status = 'favorite' WHERE isFavorite = 1")

                db.execSQL(
                    """
                    CREATE TABLE releases_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        artistId INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        releaseType TEXT NOT NULL,
                        releaseDate TEXT,
                        musicBrainzId TEXT,
                        status TEXT NOT NULL DEFAULT 'none',
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(artistId) REFERENCES artists(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO releases_new (id, artistId, title, releaseType, releaseDate, musicBrainzId, status, createdAt)
                    SELECT id, artistId, title, releaseType, releaseDate, musicBrainzId, status, createdAt FROM releases
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE releases")
                db.execSQL("ALTER TABLE releases_new RENAME TO releases")
                db.execSQL("CREATE INDEX index_releases_artistId ON releases(artistId)")
                db.execSQL("CREATE UNIQUE INDEX index_releases_musicBrainzId ON releases(musicBrainzId)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE releases ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
