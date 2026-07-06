package com.kaeru.android_music_linker.data.remote

import com.squareup.moshi.Json

data class ArtistSearchResponse(
    val artists: List<MusicBrainzArtist> = emptyList()
)

data class MusicBrainzArtist(
    val id: String,
    val name: String,
    val country: String? = null,
    val type: String? = null,
    val score: Int? = null,
    @Json(name = "disambiguation") val disambiguation: String? = null
)

data class ReleaseGroupResponse(
    @Json(name = "release-groups") val releaseGroups: List<MusicBrainzReleaseGroup> = emptyList()
)

data class MusicBrainzReleaseGroup(
    val id: String,
    val title: String,
    @Json(name = "primary-type") val primaryType: String? = null,
    @Json(name = "first-release-date") val firstReleaseDate: String? = null
)
