package com.kaeru.android_music_linker.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.kaeru.android_music_linker.data.local.entity.Release
import kotlinx.coroutines.flow.Flow

@Dao
interface ReleaseDao {
    @Query("SELECT * FROM releases ORDER BY releaseDate DESC, title COLLATE NOCASE")
    fun observeAll(): Flow<List<Release>>

    @Query("SELECT * FROM releases ORDER BY id")
    suspend fun getAll(): List<Release>

    @Query("SELECT * FROM releases WHERE artistId = :artistId ORDER BY releaseDate DESC, title COLLATE NOCASE")
    fun observeForArtist(artistId: Int): Flow<List<Release>>

    @Query("SELECT * FROM releases WHERE artistId = :artistId AND status != 'none' ORDER BY releaseDate DESC, title COLLATE NOCASE")
    fun observeFavoritesForArtist(artistId: Int): Flow<List<Release>>

    @Query("SELECT * FROM releases WHERE title LIKE '%' || :query || '%' ORDER BY releaseDate DESC, title COLLATE NOCASE")
    fun search(query: String): Flow<List<Release>>

    @Query("SELECT * FROM releases WHERE id = :id")
    suspend fun getById(id: Int): Release?

    @Query("SELECT musicBrainzId FROM releases WHERE artistId = :artistId AND musicBrainzId IS NOT NULL")
    suspend fun getMusicBrainzIdsForArtist(artistId: Int): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(release: Release): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(releases: List<Release>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(releases: List<Release>): List<Long>

    @Update
    suspend fun update(release: Release)

    @Query("UPDATE releases SET status = 'none' WHERE artistId = :artistId")
    suspend fun clearFavoritesForArtist(artistId: Int)

    @Delete
    suspend fun delete(release: Release)

    @Query("DELETE FROM releases")
    suspend fun deleteAll()
}
