package com.kaeru.android_music_linker.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.kaeru.android_music_linker.data.local.entity.Artist
import kotlinx.coroutines.flow.Flow

@Dao
interface ArtistDao {
    @Query("SELECT * FROM artists ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Artist>>

    @Query("SELECT * FROM artists ORDER BY id")
    suspend fun getAll(): List<Artist>

    @Query("SELECT * FROM artists WHERE isFavorite = 1 ORDER BY name COLLATE NOCASE")
    fun observeFavorites(): Flow<List<Artist>>

    @Query("SELECT * FROM artists WHERE name LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE")
    fun search(query: String): Flow<List<Artist>>

    @Query("SELECT * FROM artists WHERE id = :id")
    suspend fun getById(id: Int): Artist?

    @Query("SELECT * FROM artists WHERE musicBrainzId = :musicBrainzId LIMIT 1")
    suspend fun getByMusicBrainzId(musicBrainzId: String): Artist?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(artist: Artist): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(artists: List<Artist>): List<Long>

    @Update
    suspend fun update(artist: Artist)

    @Delete
    suspend fun delete(artist: Artist)

    @Query("DELETE FROM artists")
    suspend fun deleteAll()
}
