package com.kaeru.android_music_linker.data.backup

import androidx.room.withTransaction
import com.kaeru.android_music_linker.data.local.AppDatabase
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@JsonClass(generateAdapter = false)
data class MusicLinkerBackupData(
    val schemaVersion: Int,
    val exportedAt: Long,
    val artists: List<Artist>,
    val releases: List<Release>,
    val streamingLinks: List<StreamingLink>
)

data class BackupImportPreview(
    val exportedAt: Long,
    val artistCount: Int,
    val releaseCount: Int,
    val streamingLinkCount: Int
)

class MusicLinkerBackupRepository(
    private val database: AppDatabase
) {
    private val adapter = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()
        .adapter(MusicLinkerBackupData::class.java)
        .indent("  ")

    suspend fun exportJson(): String {
        val backup = MusicLinkerBackupData(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = System.currentTimeMillis(),
            artists = database.artistDao().getAll(),
            releases = database.releaseDao().getAll(),
            streamingLinks = database.streamingLinkDao().getAll()
        )
        return adapter.toJson(backup)
    }

    fun parse(json: String): MusicLinkerBackupData {
        val backup = adapter.fromJson(json) ?: error("バックアップファイルを読み込めませんでした")
        require(backup.schemaVersion == CURRENT_SCHEMA_VERSION) {
            "対応していないバックアップ形式です: ${backup.schemaVersion}"
        }
        validateReferences(backup)
        return backup
    }

    suspend fun replaceAll(backup: MusicLinkerBackupData) {
        validateReferences(backup)
        database.withTransaction {
            database.streamingLinkDao().deleteAll()
            database.releaseDao().deleteAll()
            database.artistDao().deleteAll()
            database.artistDao().insertAll(backup.artists)
            database.releaseDao().replaceAll(backup.releases)
            database.streamingLinkDao().upsertAll(backup.streamingLinks)
        }
    }

    private fun validateReferences(backup: MusicLinkerBackupData) {
        val artistIds = backup.artists.map { it.id }.toSet()
        val releaseIds = backup.releases.map { it.id }.toSet()
        require(backup.releases.all { it.artistId in artistIds }) {
            "アーティストと作品の関連が壊れています"
        }
        require(backup.streamingLinks.all { it.releaseId in releaseIds }) {
            "作品とサブスクリンクの関連が壊れています"
        }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
