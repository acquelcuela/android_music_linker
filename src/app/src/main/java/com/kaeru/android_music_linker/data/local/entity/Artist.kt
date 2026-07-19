package com.kaeru.android_music_linker.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "artists",
    indices = [Index(value = ["musicBrainzId"], unique = true)]
)
data class Artist(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val musicBrainzId: String? = null,
    val isFavorite: Boolean = false,
    val vocalKey: String? = null,
    val lastCheckedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)
