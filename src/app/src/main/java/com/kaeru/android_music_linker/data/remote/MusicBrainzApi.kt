package com.kaeru.android_music_linker.data.remote

import retrofit2.http.GET
import retrofit2.http.Query

interface MusicBrainzApi {
    @GET("artist/")
    suspend fun searchArtists(
        @Query("query") query: String,
        @Query("fmt") format: String = "json"
    ): ArtistSearchResponse

    @GET("release-group/")
    suspend fun getReleaseGroups(
        @Query("artist") artistMusicBrainzId: String,
        @Query("fmt") format: String = "json",
        @Query("limit") limit: Int = 100
    ): ReleaseGroupResponse
}
