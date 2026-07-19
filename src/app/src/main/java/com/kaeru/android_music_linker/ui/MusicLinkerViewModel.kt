package com.kaeru.android_music_linker.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kaeru.android_music_linker.data.backup.BackupImportPreview
import com.kaeru.android_music_linker.data.backup.MusicLinkerBackupData
import com.kaeru.android_music_linker.data.backup.MusicLinkerBackupRepository
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.ReleaseStatus
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import com.kaeru.android_music_linker.data.remote.MusicBrainzArtist
import com.kaeru.android_music_linker.data.repository.MusicLinkerRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class MusicLinkerUiState(
    val artists: List<Artist> = emptyList(),
    val releases: List<Release> = emptyList(),
    val streamingLinks: List<StreamingLink> = emptyList(),
    val selectedArtistId: Int? = null,
    val selectedArtistName: String? = null,
    val selectedArtistReleases: List<Release> = emptyList(),
    val selectedReleaseId: Int? = null,
    val selectedReleaseLinks: List<StreamingLink> = emptyList(),
    val expandedReleaseTypes: Set<String> = DEFAULT_EXPANDED_RELEASE_TYPES,
    val releaseStatusFilter: String? = null,
    val homeReleaseStatusFilter: String = ReleaseStatus.FAVORITE,
    val streamingLinkDrafts: Map<String, String> = emptyMap(),
    val manualReleaseTitle: String = "",
    val manualReleaseType: String = "album",
    val manualReleaseDate: String = "",
    val pendingUnfavoriteArtist: Artist? = null,
    val pendingSharedStreamingLink: PendingSharedStreamingLink? = null,
    val pendingBackupImport: BackupImportPreview? = null,
    val refreshingArtistId: Int? = null,
    val queuedRefreshArtistIds: Set<Int> = emptySet(),
    val query: String = "",
    val searchResults: List<MusicBrainzArtist> = emptyList(),
    val visibleSearchResultCount: Int = INITIAL_SEARCH_RESULT_COUNT,
    val isSearching: Boolean = false,
    val isAdding: Boolean = false,
    val isBackupRunning: Boolean = false,
    val message: String? = null
) {
    val visibleSearchResults: List<MusicBrainzArtist>
        get() = searchResults.take(visibleSearchResultCount)

    val canShowMoreSearchResults: Boolean
        get() = searchResults.size > visibleSearchResultCount
}

data class PendingSharedStreamingLink(
    val releaseId: Int,
    val service: String,
    val url: String
)

class MusicLinkerViewModel(
    private val repository: MusicLinkerRepository,
    private val backupRepository: MusicLinkerBackupRepository
) : ViewModel() {
    private val localState = MutableStateFlow(MusicLinkerUiState())
    private val refreshQueue = ArrayDeque<Artist>()
    private var refreshQueueRunning = false
    private var pendingBackupData: MusicLinkerBackupData? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<MusicLinkerUiState> =
        combine(
            repository.observeArtists(),
            repository.observeReleases(),
            repository.observeStreamingLinks(),
            localState
                .map { it.selectedReleaseId }
                .distinctUntilChanged()
                .flatMapLatest { releaseId ->
                    if (releaseId == null) {
                        flowOf(emptyList())
                    } else {
                        repository.observeStreamingLinksForRelease(releaseId)
                    }
                },
            localState
        ) { artists, allReleases, allStreamingLinks, selectedReleaseLinks, state ->
            val favoriteArtistIds = artists.map { it.id }.toSet()
            val visibleReleases = allReleases.filter { it.artistId in favoriteArtistIds }
            state.copy(
                artists = artists,
                releases = visibleReleases,
                streamingLinks = allStreamingLinks,
                selectedArtistReleases = state.selectedArtistId
                    ?.let { artistId -> visibleReleases.filter { it.artistId == artistId } }
                    .orEmpty(),
                selectedReleaseLinks = selectedReleaseLinks
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MusicLinkerUiState()
        )

    fun updateQuery(query: String) {
        localState.update { it.copy(query = query, message = null) }
    }

    fun search() {
        val query = localState.value.query.trim()
        if (query.isEmpty()) return

        viewModelScope.launch {
            localState.update { it.copy(isSearching = true, message = null) }
            runCatching { repository.searchArtists(query) }
                .onSuccess { results ->
                    localState.update {
                        it.copy(
                            searchResults = results,
                            visibleSearchResultCount = INITIAL_SEARCH_RESULT_COUNT,
                            isSearching = false,
                            message = if (results.isEmpty()) "候補が見つかりませんでした" else null
                        )
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(
                            isSearching = false,
                            message = error.localizedMessage ?: "検索に失敗しました"
                        )
                    }
                }
        }
    }

    fun addFavoriteArtist(artist: MusicBrainzArtist) {
        viewModelScope.launch {
            localState.update { it.copy(isAdding = true, message = null) }
            runCatching {
                repository.addFavoriteArtistWithReleases(artist)
            }.onSuccess { addedArtist ->
                    localState.update {
                        it.copy(
                            isAdding = false,
                            selectedArtistId = addedArtist?.id ?: it.selectedArtistId,
                            selectedArtistName = addedArtist?.name ?: it.selectedArtistName,
                            selectedReleaseId = null,
                            releaseStatusFilter = null,
                            streamingLinkDrafts = emptyMap(),
                            searchResults = emptyList(),
                            visibleSearchResultCount = INITIAL_SEARCH_RESULT_COUNT,
                            message = if (addedArtist == null) {
                                "登録できませんでした"
                            } else {
                                "追加しました。作品リストを表示しています"
                            }
                        )
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(
                            isAdding = false,
                            message = error.localizedMessage ?: "追加に失敗しました"
                        )
                    }
                }
        }
    }

    fun showMoreSearchResults() {
        localState.update {
            it.copy(visibleSearchResultCount = it.visibleSearchResultCount + SEARCH_RESULT_PAGE_SIZE)
        }
    }

    fun selectArtist(artist: Artist) {
        localState.update {
            it.copy(
                selectedArtistId = artist.id,
                selectedArtistName = artist.name,
                selectedReleaseId = null,
                releaseStatusFilter = null,
                streamingLinkDrafts = emptyMap(),
                manualReleaseTitle = "",
                manualReleaseDate = "",
                message = null
            )
        }
    }

    fun clearSelectedArtist() {
        localState.update {
            it.copy(
                selectedArtistId = null,
                selectedArtistName = null,
                selectedReleaseId = null,
                releaseStatusFilter = null,
                streamingLinkDrafts = emptyMap(),
                message = null
            )
        }
    }

    fun toggleReleaseType(releaseType: String) {
        localState.update {
            val expandedTypes = if (releaseType in it.expandedReleaseTypes) {
                it.expandedReleaseTypes - releaseType
            } else {
                it.expandedReleaseTypes + releaseType
            }
            it.copy(expandedReleaseTypes = expandedTypes)
        }
    }

    fun cycleReleaseStatus(release: Release) {
        viewModelScope.launch {
            runCatching { repository.cycleReleaseStatus(release) }
                .onFailure { error ->
                    localState.update {
                        it.copy(message = error.localizedMessage ?: "お気に入り更新に失敗しました")
                    }
                }
        }
    }

    fun toggleReleasePinned(release: Release) {
        viewModelScope.launch {
            runCatching { repository.toggleReleasePinned(release) }
                .onFailure { error ->
                    localState.update {
                        it.copy(message = error.localizedMessage ?: "ピンの更新に失敗しました")
                    }
                }
        }
    }

    fun requestUnfavoriteArtist(artist: Artist) {
        localState.update {
            it.copy(
                pendingUnfavoriteArtist = artist,
                message = null
            )
        }
    }

    fun dismissUnfavoriteArtist() {
        localState.update { it.copy(pendingUnfavoriteArtist = null) }
    }

    fun confirmUnfavoriteArtist() {
        val artist = localState.value.pendingUnfavoriteArtist ?: return
        viewModelScope.launch {
            runCatching { repository.unfavoriteArtistAndReleases(artist) }
                .onSuccess {
                    localState.update { state ->
                        state.copy(
                            pendingUnfavoriteArtist = null,
                            selectedArtistId = if (state.selectedArtistId == artist.id) null else state.selectedArtistId,
                            selectedArtistName = if (state.selectedArtistId == artist.id) null else state.selectedArtistName,
                            selectedReleaseId = if (state.selectedArtistId == artist.id) null else state.selectedReleaseId,
                            releaseStatusFilter = if (state.selectedArtistId == artist.id) null else state.releaseStatusFilter,
                            streamingLinkDrafts = if (state.selectedArtistId == artist.id) emptyMap() else state.streamingLinkDrafts,
                            message = "${artist.name} のお気に入りを解除しました"
                        )
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(
                            pendingUnfavoriteArtist = null,
                            message = error.localizedMessage ?: "お気に入り解除に失敗しました"
                        )
                    }
                }
        }
    }

    fun updateArtistVocalKey(artist: Artist, vocalKey: String?) {
        viewModelScope.launch {
            runCatching { repository.updateArtistVocalKey(artist, vocalKey) }
                .onSuccess {
                    localState.update {
                        it.copy(message = "${artist.name} のキーを更新しました")
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(message = error.localizedMessage ?: "キーの更新に失敗しました")
                    }
                }
        }
    }

    fun selectRelease(release: Release) {
        localState.update {
            it.copy(
                selectedReleaseId = if (it.selectedReleaseId == release.id) null else release.id,
                streamingLinkDrafts = emptyMap(),
                message = null
            )
        }
    }

    fun showNoStreamingLinksMessage(release: Release) {
        localState.update {
            it.copy(
                selectedReleaseId = release.id,
                message = "「${release.title}」のサブスクリンクはまだ登録されていません"
            )
        }
    }

    fun setReleaseStatusFilter(status: String?) {
        localState.update {
            it.copy(
                releaseStatusFilter = status,
                selectedReleaseId = null,
                streamingLinkDrafts = emptyMap(),
                message = null
            )
        }
    }

    fun setHomeReleaseStatusFilter(status: String) {
        localState.update { it.copy(homeReleaseStatusFilter = status) }
    }

    fun updateStreamingLinkDraft(service: String, url: String) {
        localState.update {
            it.copy(streamingLinkDrafts = it.streamingLinkDrafts + (service to url))
        }
    }

    fun saveStreamingLink(release: Release, service: String) {
        val url = localState.value.streamingLinkDrafts[service]?.trim().orEmpty()
        if (url.isEmpty()) {
            localState.update { it.copy(message = "URLを入力してください") }
            return
        }

        viewModelScope.launch {
            runCatching { repository.saveStreamingLink(release.id, service, url) }
                .onSuccess {
                    localState.update {
                        it.copy(
                            streamingLinkDrafts = it.streamingLinkDrafts - service,
                            message = "$service のリンクを保存しました"
                        )
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(message = error.localizedMessage ?: "リンク保存に失敗しました")
                    }
                }
        }
    }

    fun receiveSharedStreamingLink(releaseId: Int?, service: String?, url: String?) {
        if (releaseId == null || service.isNullOrBlank() || url.isNullOrBlank()) {
            localState.update {
                it.copy(message = "登録先の作品が分かりません。先に作品のGoogle検索ボタンから開いてください")
            }
            return
        }

        localState.update {
            it.copy(
                pendingSharedStreamingLink = PendingSharedStreamingLink(
                    releaseId = releaseId,
                    service = service,
                    url = url
                ),
                message = null
            )
        }
    }

    fun confirmSharedStreamingLink() {
        val pendingLink = localState.value.pendingSharedStreamingLink ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveStreamingLink(
                    releaseId = pendingLink.releaseId,
                    service = pendingLink.service,
                    url = pendingLink.url
                )
            }.onSuccess {
                localState.update {
                    it.copy(
                        pendingSharedStreamingLink = null,
                        message = "${pendingLink.service} のリンクを保存しました"
                    )
                }
            }.onFailure { error ->
                localState.update {
                    it.copy(
                        pendingSharedStreamingLink = null,
                        message = error.localizedMessage ?: "リンク保存に失敗しました"
                    )
                }
            }
        }
    }

    fun dismissSharedStreamingLink() {
        localState.update { it.copy(pendingSharedStreamingLink = null) }
    }

    fun refreshSelectedArtistReleases() {
        val state = localState.value
        val artist = state.artists.firstOrNull { it.id == state.selectedArtistId } ?: return
        queueArtistReleaseRefresh(artist)
    }

    fun queueArtistReleaseRefresh(artist: Artist) {
        if (artist.musicBrainzId == null) {
            localState.update { it.copy(message = "${artist.name} はMusicBrainz IDがないため更新できません") }
            return
        }

        val state = localState.value
        if (state.refreshingArtistId == artist.id || artist.id in state.queuedRefreshArtistIds) {
            localState.update { it.copy(message = "${artist.name} はすでに更新キューに入っています") }
            return
        }

        refreshQueue.addLast(artist)
        localState.update {
            it.copy(
                queuedRefreshArtistIds = it.queuedRefreshArtistIds + artist.id,
                message = "${artist.name} を更新キューに追加しました"
            )
        }
        startRefreshQueueIfNeeded()
    }

    private fun startRefreshQueueIfNeeded() {
        if (refreshQueueRunning) return
        refreshQueueRunning = true

        viewModelScope.launch {
            while (refreshQueue.isNotEmpty()) {
                val queuedArtist = refreshQueue.removeFirst()
                val artist = localState.value.artists.firstOrNull { it.id == queuedArtist.id }
                if (artist?.musicBrainzId == null) {
                    localState.update {
                        it.copy(queuedRefreshArtistIds = it.queuedRefreshArtistIds - queuedArtist.id)
                    }
                    continue
                }

                val startedAt = System.currentTimeMillis()
                localState.update {
                    it.copy(
                        isAdding = true,
                        refreshingArtistId = artist.id,
                        queuedRefreshArtistIds = it.queuedRefreshArtistIds - artist.id,
                        message = "${artist.name} の作品を更新中です..."
                    )
                }

                val result = runCatching { repository.refreshReleasesForArtist(artist) }
                val remainingProgressDelay = MIN_REFRESH_PROGRESS_MS - (System.currentTimeMillis() - startedAt)
                if (remainingProgressDelay > 0) {
                    delay(remainingProgressDelay)
                }

                result.onSuccess { addedCount ->
                    localState.update {
                        it.copy(
                            isAdding = refreshQueue.isNotEmpty(),
                            refreshingArtistId = null,
                            message = "${artist.name} の作品を更新しました。追加: ${addedCount}件"
                        )
                    }
                }.onFailure { error ->
                    localState.update {
                        it.copy(
                            isAdding = refreshQueue.isNotEmpty(),
                            refreshingArtistId = null,
                            message = error.localizedMessage ?: "${artist.name} の作品更新に失敗しました"
                        )
                    }
                }

                if (refreshQueue.isNotEmpty()) {
                    delay(REFRESH_JOB_INTERVAL_MS)
                }
            }

            refreshQueueRunning = false
            localState.update {
                it.copy(
                    isAdding = false,
                    refreshingArtistId = null,
                    queuedRefreshArtistIds = emptySet()
                )
            }
        }
    }

    fun updateManualReleaseTitle(title: String) {
        localState.update { it.copy(manualReleaseTitle = title) }
    }

    fun updateManualReleaseType(releaseType: String) {
        localState.update { it.copy(manualReleaseType = releaseType) }
    }

    fun updateManualReleaseDate(date: String) {
        localState.update { it.copy(manualReleaseDate = date) }
    }

    fun addManualRelease() {
        val state = localState.value
        val artistId = state.selectedArtistId
        val title = state.manualReleaseTitle.trim()
        if (artistId == null) {
            localState.update { it.copy(message = "アーティストを選択してください") }
            return
        }
        if (title.isEmpty()) {
            localState.update { it.copy(message = "作品名を入力してください") }
            return
        }

        viewModelScope.launch {
            runCatching {
                repository.addManualRelease(
                    artistId = artistId,
                    title = title,
                    releaseType = state.manualReleaseType,
                    releaseDate = state.manualReleaseDate
                )
            }.onSuccess { added ->
                localState.update {
                    it.copy(
                        manualReleaseTitle = "",
                        manualReleaseDate = "",
                        message = if (added) "作品を追加しました" else "作品を追加できませんでした"
                    )
                }
            }.onFailure { error ->
                localState.update {
                    it.copy(message = error.localizedMessage ?: "作品追加に失敗しました")
                }
            }
        }
    }

    fun createBackupJson(onCreated: (fileName: String, json: String) -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isBackupRunning = true, message = null) }
            runCatching { backupRepository.exportJson() }
                .onSuccess { json ->
                    onCreated(backupFileName(), json)
                    localState.update {
                        it.copy(
                            isBackupRunning = false,
                            message = "バックアップの保存先を選択してください"
                        )
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(
                            isBackupRunning = false,
                            message = error.localizedMessage ?: "バックアップ作成に失敗しました"
                        )
                    }
                }
        }
    }

    fun onBackupFileWritten() {
        localState.update { it.copy(message = "バックアップを書き出しました") }
    }

    fun onBackupFileWriteFailed(message: String?) {
        localState.update { it.copy(message = message ?: "バックアップ書き出しに失敗しました") }
    }

    fun prepareBackupImport(json: String) {
        viewModelScope.launch {
            localState.update { it.copy(isBackupRunning = true, message = null) }
            runCatching { backupRepository.parse(json) }
                .onSuccess { backup ->
                    pendingBackupData = backup
                    localState.update {
                        it.copy(
                            isBackupRunning = false,
                            pendingBackupImport = BackupImportPreview(
                                exportedAt = backup.exportedAt,
                                artistCount = backup.artists.size,
                                releaseCount = backup.releases.size,
                                streamingLinkCount = backup.streamingLinks.size
                            )
                        )
                    }
                }
                .onFailure { error ->
                    pendingBackupData = null
                    localState.update {
                        it.copy(
                            isBackupRunning = false,
                            pendingBackupImport = null,
                            message = error.localizedMessage ?: "バックアップファイルを読み込めませんでした"
                        )
                    }
                }
        }
    }

    fun confirmBackupImport() {
        val backup = pendingBackupData ?: return
        viewModelScope.launch {
            localState.update { it.copy(isBackupRunning = true, message = null) }
            runCatching { backupRepository.replaceAll(backup) }
                .onSuccess {
                    pendingBackupData = null
                    localState.update {
                        it.copy(
                            isBackupRunning = false,
                            pendingBackupImport = null,
                            selectedArtistId = null,
                            selectedArtistName = null,
                            selectedReleaseId = null,
                            streamingLinkDrafts = emptyMap(),
                            message = "バックアップを取り込みました"
                        )
                    }
                }
                .onFailure { error ->
                    localState.update {
                        it.copy(
                            isBackupRunning = false,
                            message = error.localizedMessage ?: "バックアップ取り込みに失敗しました"
                        )
                    }
                }
        }
    }

    fun dismissBackupImport() {
        pendingBackupData = null
        localState.update { it.copy(pendingBackupImport = null) }
    }

    class Factory(
        private val repository: MusicLinkerRepository,
        private val backupRepository: MusicLinkerBackupRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MusicLinkerViewModel::class.java)) {
                return MusicLinkerViewModel(repository, backupRepository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}

fun formatBackupTimestamp(timestamp: Long): String =
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")
        .format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))

private fun backupFileName(): String {
    val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
        .format(Instant.now().atZone(ZoneId.systemDefault()))
    return "kaeruMLK_backup_$timestamp.json"
}

private const val INITIAL_SEARCH_RESULT_COUNT = 10
private const val SEARCH_RESULT_PAGE_SIZE = 10
private const val MIN_REFRESH_PROGRESS_MS = 500L
private const val REFRESH_JOB_INTERVAL_MS = 1_200L

private val DEFAULT_EXPANDED_RELEASE_TYPES = setOf("album", "single", "ep", "compilation")
