package com.kaeru.android_music_linker.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.kaeru.android_music_linker.data.local.dao.ArtistDao
import com.kaeru.android_music_linker.data.local.dao.ReleaseDao
import com.kaeru.android_music_linker.data.local.dao.StreamingLinkDao
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.StreamingLink

@Database(
    entities = [Artist::class, Release::class, StreamingLink::class],
    version = 1,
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
                ).build().also { instance = it }
            }
    }
}
