package com.kaeru.android_music_linker.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamingLinkDao {
    @Query("SELECT * FROM streaming_links ORDER BY releaseId, service")
    fun observeAll(): Flow<List<StreamingLink>>

    @Query("SELECT * FROM streaming_links ORDER BY id")
    suspend fun getAll(): List<StreamingLink>

    @Query("SELECT * FROM streaming_links WHERE releaseId = :releaseId ORDER BY service")
    fun observeForRelease(releaseId: Int): Flow<List<StreamingLink>>

    @Query("SELECT * FROM streaming_links WHERE id = :id")
    suspend fun getById(id: Int): StreamingLink?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(link: StreamingLink): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(links: List<StreamingLink>): List<Long>

    @Update
    suspend fun update(link: StreamingLink)

    @Delete
    suspend fun delete(link: StreamingLink)

    @Query("DELETE FROM streaming_links")
    suspend fun deleteAll()
}
