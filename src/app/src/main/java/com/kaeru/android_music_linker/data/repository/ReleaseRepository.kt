package com.kaeru.android_music_linker.data.repository

import com.kaeru.android_music_linker.data.local.dao.ReleaseDao
import com.kaeru.android_music_linker.data.local.entity.Release
import kotlinx.coroutines.flow.Flow

class ReleaseRepository(
    private val releaseDao: ReleaseDao
) {
    fun observeAll(): Flow<List<Release>> = releaseDao.observeAll()

    fun observeForArtist(artistId: Int): Flow<List<Release>> =
        releaseDao.observeForArtist(artistId)

    fun observeFavoritesForArtist(artistId: Int): Flow<List<Release>> =
        releaseDao.observeFavoritesForArtist(artistId)

    fun search(query: String): Flow<List<Release>> = releaseDao.search(query)

    suspend fun getById(id: Int): Release? = releaseDao.getById(id)

    suspend fun getMusicBrainzIdsForArtist(artistId: Int): Set<String> =
        releaseDao.getMusicBrainzIdsForArtist(artistId).toSet()

    suspend fun insert(release: Release): Long = releaseDao.insert(release)

    suspend fun insertAll(releases: List<Release>): List<Long> = releaseDao.insertAll(releases)

    suspend fun update(release: Release) = releaseDao.update(release)

    suspend fun clearFavoritesForArtist(artistId: Int) =
        releaseDao.clearFavoritesForArtist(artistId)

    suspend fun delete(release: Release) = releaseDao.delete(release)
}
