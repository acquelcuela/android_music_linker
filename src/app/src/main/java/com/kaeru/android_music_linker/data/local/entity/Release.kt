package com.kaeru.android_music_linker.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "releases",
    foreignKeys = [
        ForeignKey(
            entity = Artist::class,
            parentColumns = ["id"],
            childColumns = ["artistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("artistId"),
        Index(value = ["musicBrainzId"], unique = true)
    ]
)
data class Release(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val artistId: Int,
    val title: String,
    val releaseType: String,
    val releaseDate: String? = null,
    val musicBrainzId: String? = null,
    val status: String = ReleaseStatus.NONE,
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

object ReleaseStatus {
    const val NONE = "none"
    const val FAVORITE = "favorite"
    const val BEST = "best"
    const val LIVE = "live"

    private val cycle = listOf(FAVORITE, BEST, LIVE, NONE)

    fun next(current: String): String {
        val index = cycle.indexOf(current)
        return if (index == -1) FAVORITE else cycle[(index + 1) % cycle.size]
    }
}
