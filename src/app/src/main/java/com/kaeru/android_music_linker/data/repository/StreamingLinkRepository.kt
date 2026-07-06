package com.kaeru.android_music_linker.data.repository

import com.kaeru.android_music_linker.data.local.dao.StreamingLinkDao
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import kotlinx.coroutines.flow.Flow

class StreamingLinkRepository(
    private val streamingLinkDao: StreamingLinkDao
) {
    fun observeAll(): Flow<List<StreamingLink>> = streamingLinkDao.observeAll()

    fun observeForRelease(releaseId: Int): Flow<List<StreamingLink>> =
        streamingLinkDao.observeForRelease(releaseId)

    suspend fun getById(id: Int): StreamingLink? = streamingLinkDao.getById(id)

    suspend fun upsert(link: StreamingLink): Long = streamingLinkDao.upsert(link)

    suspend fun update(link: StreamingLink) = streamingLinkDao.update(link)

    suspend fun delete(link: StreamingLink) = streamingLinkDao.delete(link)
}
