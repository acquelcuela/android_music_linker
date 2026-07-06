package com.kaeru.android_music_linker.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "streaming_links",
    foreignKeys = [
        ForeignKey(
            entity = Release::class,
            parentColumns = ["id"],
            childColumns = ["releaseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("releaseId"),
        Index(value = ["releaseId", "service"], unique = true)
    ]
)
data class StreamingLink(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val releaseId: Int,
    val service: String,
    val url: String,
    val updatedAt: Long = System.currentTimeMillis()
)
