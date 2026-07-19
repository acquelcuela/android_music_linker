package com.kaeru.android_music_linker.data.backup

import androidx.room.withTransaction
import com.kaeru.android_music_linker.data.local.AppDatabase
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.ReleaseStatus
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.json.JSONObject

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
        val schemaVersion = JSONObject(json).optInt("schemaVersion", -1)
        require(schemaVersion in 1..CURRENT_SCHEMA_VERSION) {
            "対応していないバックアップ形式です: $schemaVersion"
        }
        val migratedJson = if (schemaVersion < 3) migrateFavoriteFlagToStatus(json) else json
        val backup = adapter.fromJson(migratedJson) ?: error("バックアップファイルを読み込めませんでした")
        validateReferences(backup)
        return backup
    }

    private fun migrateFavoriteFlagToStatus(json: String): String {
        val root = JSONObject(json)
        val releases = root.optJSONArray("releases") ?: return json
        for (index in 0 until releases.length()) {
            val release = releases.getJSONObject(index)
            val wasFavorite = release.optBoolean("isFavorite", false)
            release.put("status", if (wasFavorite) ReleaseStatus.FAVORITE else ReleaseStatus.NONE)
        }
        return root.toString()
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
        const val CURRENT_SCHEMA_VERSION = 4
    }
}
