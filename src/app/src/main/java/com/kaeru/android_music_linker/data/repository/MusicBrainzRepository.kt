package com.kaeru.android_music_linker.data.repository

import com.kaeru.android_music_linker.data.remote.MusicBrainzApi
import com.kaeru.android_music_linker.data.remote.MusicBrainzArtist
import com.kaeru.android_music_linker.data.remote.MusicBrainzReleaseGroup

class MusicBrainzRepository(
    private val api: MusicBrainzApi
) {
    suspend fun searchArtists(query: String): List<MusicBrainzArtist> =
        api.searchArtists(query).artists

    suspend fun getReleaseGroups(artistMusicBrainzId: String): List<MusicBrainzReleaseGroup> =
        api.getReleaseGroups(artistMusicBrainzId).releaseGroups
}
