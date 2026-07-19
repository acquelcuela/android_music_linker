package com.kaeru.android_music_linker.data.repository

import com.kaeru.android_music_linker.data.local.dao.ArtistDao
import com.kaeru.android_music_linker.data.local.entity.Artist
import kotlinx.coroutines.flow.Flow

class ArtistRepository(
    private val artistDao: ArtistDao
) {
    fun observeAll(): Flow<List<Artist>> = artistDao.observeAll()

    fun observeFavorites(): Flow<List<Artist>> = artistDao.observeFavorites()

    fun search(query: String): Flow<List<Artist>> = artistDao.search(query)

    suspend fun getById(id: Int): Artist? = artistDao.getById(id)

    suspend fun getByMusicBrainzId(musicBrainzId: String): Artist? =
        artistDao.getByMusicBrainzId(musicBrainzId)

    suspend fun insert(artist: Artist): Long = artistDao.insert(artist)

    suspend fun update(artist: Artist) = artistDao.update(artist)

    suspend fun updateVocalKey(artist: Artist, vocalKey: String?) =
        artistDao.update(artist.copy(vocalKey = vocalKey))

    suspend fun delete(artist: Artist) = artistDao.delete(artist)
}
