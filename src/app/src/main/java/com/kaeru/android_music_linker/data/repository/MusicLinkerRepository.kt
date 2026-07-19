package com.kaeru.android_music_linker.data.repository

import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.ReleaseStatus
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import com.kaeru.android_music_linker.data.remote.MusicBrainzArtist
import com.kaeru.android_music_linker.data.remote.MusicBrainzReleaseGroup
import kotlinx.coroutines.flow.Flow

class MusicLinkerRepository(
    private val artistRepository: ArtistRepository,
    private val releaseRepository: ReleaseRepository,
    private val streamingLinkRepository: StreamingLinkRepository,
    private val musicBrainzRepository: MusicBrainzRepository
) {
    fun observeArtists(): Flow<List<Artist>> = artistRepository.observeFavorites()

    fun observeReleases(): Flow<List<Release>> = releaseRepository.observeAll()

    fun observeReleasesForArtist(artistId: Int): Flow<List<Release>> =
        releaseRepository.observeForArtist(artistId)

    fun observeStreamingLinks(): Flow<List<StreamingLink>> = streamingLinkRepository.observeAll()

    fun observeStreamingLinksForRelease(releaseId: Int): Flow<List<StreamingLink>> =
        streamingLinkRepository.observeForRelease(releaseId)

    suspend fun searchArtists(query: String): List<MusicBrainzArtist> =
        musicBrainzRepository.searchArtists(query.trim())

    suspend fun addFavoriteArtistWithReleases(artist: MusicBrainzArtist): Artist? {
        artistRepository.getByMusicBrainzId(artist.id)?.let { existing ->
            if (!existing.isFavorite) {
                val favoriteArtist = existing.copy(isFavorite = true)
                artistRepository.update(favoriteArtist)
                return favoriteArtist
            }
            return existing
        }

        val artistId = artistRepository.insert(
            Artist(
                name = artist.name,
                musicBrainzId = artist.id,
                isFavorite = true
            )
        )
        if (artistId <= 0) return null

        val releases = musicBrainzRepository.getReleaseGroups(artist.id)
            .mapNotNull { it.toRelease(artistId.toInt()) }
        releaseRepository.insertAll(releases)
        return Artist(
            id = artistId.toInt(),
            name = artist.name,
            musicBrainzId = artist.id,
            isFavorite = true
        )
    }

    suspend fun cycleReleaseStatus(release: Release) {
        releaseRepository.update(release.copy(status = ReleaseStatus.next(release.status)))
    }

    suspend fun toggleReleasePinned(release: Release) {
        releaseRepository.update(release.copy(isPinned = !release.isPinned))
    }

    suspend fun unfavoriteArtistAndReleases(artist: Artist) {
        artistRepository.update(artist.copy(isFavorite = false))
        releaseRepository.clearFavoritesForArtist(artist.id)
    }

    suspend fun updateArtistVocalKey(artist: Artist, vocalKey: String?) {
        artistRepository.updateVocalKey(artist, vocalKey)
    }

    suspend fun saveStreamingLink(releaseId: Int, service: String, url: String) {
        streamingLinkRepository.upsert(
            StreamingLink(
                releaseId = releaseId,
                service = service,
                url = url.trim()
            )
        )
    }

    suspend fun refreshReleasesForArtist(artist: Artist): Int {
        val musicBrainzId = artist.musicBrainzId ?: return 0
        val existingIds = releaseRepository.getMusicBrainzIdsForArtist(artist.id)
        val newReleases = musicBrainzRepository.getReleaseGroups(musicBrainzId)
            .filterNot { it.id in existingIds }
            .mapNotNull { it.toRelease(artist.id) }
        return releaseRepository.insertAll(newReleases).count { it > 0 }
    }

    suspend fun addManualRelease(
        artistId: Int,
        title: String,
        releaseType: String,
        releaseDate: String?
    ): Boolean {
        val id = releaseRepository.insert(
            Release(
                artistId = artistId,
                title = title.trim(),
                releaseType = releaseType,
                releaseDate = releaseDate?.trim()?.ifBlank { null }
            )
        )
        return id > 0
    }

    private fun MusicBrainzReleaseGroup.toRelease(artistId: Int): Release? {
        val type = primaryType?.lowercase()?.replace(" ", "_") ?: return null
        if (type !in supportedReleaseTypes) return null

        return Release(
            artistId = artistId,
            title = title,
            releaseType = type,
            releaseDate = firstReleaseDate,
            musicBrainzId = id
        )
    }

    private companion object {
        val supportedReleaseTypes = setOf("album", "single", "ep", "compilation")
    }
}
