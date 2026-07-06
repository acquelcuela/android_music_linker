package com.kaeru.android_music_linker

import android.content.Intent
import android.content.ContentResolver
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kaeru.android_music_linker.data.backup.MusicLinkerBackupRepository
import com.kaeru.android_music_linker.data.local.AppDatabase
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.StreamingLink
import com.kaeru.android_music_linker.data.remote.MusicBrainzArtist
import com.kaeru.android_music_linker.data.remote.MusicBrainzClient
import com.kaeru.android_music_linker.data.repository.ArtistRepository
import com.kaeru.android_music_linker.data.repository.MusicBrainzRepository
import com.kaeru.android_music_linker.data.repository.MusicLinkerRepository
import com.kaeru.android_music_linker.data.repository.ReleaseRepository
import com.kaeru.android_music_linker.data.repository.StreamingLinkRepository
import com.kaeru.android_music_linker.ui.MusicLinkerUiState
import com.kaeru.android_music_linker.ui.MusicLinkerViewModel
import com.kaeru.android_music_linker.ui.formatBackupTimestamp
import com.kaeru.android_music_linker.ui.theme.Android_music_linkerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.net.URL

class MainActivity : ComponentActivity() {
    private val viewModel: MusicLinkerViewModel by viewModels {
        val database = AppDatabase.getInstance(applicationContext)
        MusicLinkerViewModel.Factory(
            MusicLinkerRepository(
                artistRepository = ArtistRepository(database.artistDao()),
                releaseRepository = ReleaseRepository(database.releaseDao()),
                streamingLinkRepository = StreamingLinkRepository(database.streamingLinkDao()),
                musicBrainzRepository = MusicBrainzRepository(MusicBrainzClient.api)
            ),
            backupRepository = MusicLinkerBackupRepository(database)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleSharedTextIntent(intent)
        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val context = LocalContext.current
            val coroutineScope = rememberCoroutineScope()
            var pendingBackupJson by remember { mutableStateOf<String?>(null) }
            val createBackupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                val json = pendingBackupJson
                pendingBackupJson = null
                if (uri == null || json == null) return@rememberLauncherForActivityResult
                coroutineScope.launch {
                    runCatching {
                        writeTextToUri(context.contentResolver, uri, json)
                    }.onSuccess {
                        viewModel.onBackupFileWritten()
                    }.onFailure { error ->
                        viewModel.onBackupFileWriteFailed(error.localizedMessage)
                    }
                }
            }
            val openBackupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                coroutineScope.launch {
                    runCatching {
                        readTextFromUri(context.contentResolver, uri)
                    }.onSuccess { json ->
                        viewModel.prepareBackupImport(json)
                    }.onFailure { error ->
                        viewModel.onBackupFileWriteFailed(error.localizedMessage)
                    }
                }
            }

            Android_music_linkerTheme {
                var browserTarget by remember { mutableStateOf<BrowserSearchTarget?>(null) }

                MusicLinkerScreen(
                    state = uiState,
                    onQueryChange = viewModel::updateQuery,
                    onSearch = viewModel::search,
                    onAddArtist = viewModel::addFavoriteArtist,
                    onShowMoreSearchResults = viewModel::showMoreSearchResults,
                    onSelectArtist = viewModel::selectArtist,
                    onRequestUnfavoriteArtist = viewModel::requestUnfavoriteArtist,
                    onClearSelectedArtist = viewModel::clearSelectedArtist,
                    onToggleReleaseType = viewModel::toggleReleaseType,
                    onToggleReleaseFavorite = viewModel::toggleReleaseFavorite,
                    onSelectRelease = viewModel::selectRelease,
                    onNoStreamingLinks = viewModel::showNoStreamingLinksMessage,
                    onToggleFavoriteReleasesOnly = viewModel::toggleFavoriteReleasesOnly,
                    onStreamingLinkChange = viewModel::updateStreamingLinkDraft,
                    onSaveStreamingLink = viewModel::saveStreamingLink,
                    onRefreshSelectedArtistReleases = viewModel::refreshSelectedArtistReleases,
                    onQueueArtistRefresh = viewModel::queueArtistReleaseRefresh,
                    onManualReleaseTitleChange = viewModel::updateManualReleaseTitle,
                    onManualReleaseTypeChange = viewModel::updateManualReleaseType,
                    onManualReleaseDateChange = viewModel::updateManualReleaseDate,
                    onAddManualRelease = viewModel::addManualRelease,
                    onExportBackup = {
                        viewModel.createBackupJson { fileName, json ->
                            pendingBackupJson = json
                            createBackupLauncher.launch(fileName)
                        }
                    },
                    onImportBackup = {
                        openBackupLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                    },
                    onSearchStreamingLink = { artistName, release, service ->
                        savePendingStreamingLinkTarget(release.id, service)
                        browserTarget = BrowserSearchTarget(
                            releaseId = release.id,
                            service = service,
                            url = serviceSearchUrl(
                                service = service,
                                query = "$artistName ${release.title}"
                            )
                        )
                    },
                    browserTarget = browserTarget,
                    onBrowserLinkLongPressed = { target, url ->
                        viewModel.receiveSharedStreamingLink(
                            releaseId = target.releaseId,
                            service = target.service,
                            url = url
                        )
                        browserTarget = null
                    },
                    onCloseBrowser = {
                        browserTarget = null
                    },
                    onOpenStreamingLink = { url ->
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    onConfirmUnfavoriteArtist = viewModel::confirmUnfavoriteArtist,
                    onDismissUnfavoriteArtist = viewModel::dismissUnfavoriteArtist,
                    onConfirmSharedStreamingLink = viewModel::confirmSharedStreamingLink,
                    onDismissSharedStreamingLink = viewModel::dismissSharedStreamingLink,
                    onConfirmBackupImport = viewModel::confirmBackupImport,
                    onDismissBackupImport = viewModel::dismissBackupImport,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedTextIntent(intent)
    }

    private fun handleSharedTextIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val sharedUrl = intent.getStringExtra(Intent.EXTRA_TEXT)?.extractFirstUrl() ?: return
        val preferences = pendingStreamingLinkPreferences()
        viewModel.receiveSharedStreamingLink(
            releaseId = preferences.getInt(PENDING_RELEASE_ID, 0).takeIf { it > 0 },
            service = preferences.getString(PENDING_SERVICE, null),
            url = sharedUrl
        )
    }

    private fun savePendingStreamingLinkTarget(releaseId: Int, service: String) {
        pendingStreamingLinkPreferences()
            .edit()
            .putInt(PENDING_RELEASE_ID, releaseId)
            .putString(PENDING_SERVICE, service)
            .apply()
    }

    private fun pendingStreamingLinkPreferences(): SharedPreferences =
        getSharedPreferences(PENDING_STREAMING_LINK_PREFS, MODE_PRIVATE)
}

@Composable
fun MusicLinkerScreen(
    state: MusicLinkerUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onAddArtist: (MusicBrainzArtist) -> Unit,
    onShowMoreSearchResults: () -> Unit,
    onSelectArtist: (Artist) -> Unit,
    onRequestUnfavoriteArtist: (Artist) -> Unit,
    onClearSelectedArtist: () -> Unit,
    onToggleReleaseType: (String) -> Unit,
    onToggleReleaseFavorite: (Release) -> Unit,
    onSelectRelease: (Release) -> Unit,
    onNoStreamingLinks: (Release) -> Unit,
    onToggleFavoriteReleasesOnly: () -> Unit,
    onStreamingLinkChange: (String, String) -> Unit,
    onSaveStreamingLink: (Release, String) -> Unit,
    onRefreshSelectedArtistReleases: () -> Unit,
    onQueueArtistRefresh: (Artist) -> Unit,
    onManualReleaseTitleChange: (String) -> Unit,
    onManualReleaseTypeChange: (String) -> Unit,
    onManualReleaseDateChange: (String) -> Unit,
    onAddManualRelease: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onSearchStreamingLink: (String, Release, String) -> Unit,
    browserTarget: BrowserSearchTarget?,
    onBrowserLinkLongPressed: (BrowserSearchTarget, String) -> Unit,
    onCloseBrowser: () -> Unit,
    onOpenStreamingLink: (String) -> Unit,
    onConfirmUnfavoriteArtist: () -> Unit,
    onDismissUnfavoriteArtist: () -> Unit,
    onConfirmSharedStreamingLink: () -> Unit,
    onDismissSharedStreamingLink: () -> Unit,
    onConfirmBackupImport: () -> Unit,
    onDismissBackupImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.Home) }
    val newTabState = remember { NewTabState() }
    BackHandler(enabled = selectedTab == AppTab.Add) {
        selectedTab = AppTab.Artists
    }

    state.pendingUnfavoriteArtist?.let { artist ->
        AlertDialog(
            onDismissRequest = onDismissUnfavoriteArtist,
            title = { Text("お気に入り解除しますか？") },
            text = {
                Text("${artist.name} をアーティスト一覧から外します。このアーティストでお気に入りにした作品も解除します。")
            },
            confirmButton = {
                TextButton(onClick = onConfirmUnfavoriteArtist) {
                    Text("解除")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissUnfavoriteArtist) {
                    Text("キャンセル")
                }
            }
        )
    }

    state.pendingSharedStreamingLink?.let { pendingLink ->
        AlertDialog(
            onDismissRequest = onDismissSharedStreamingLink,
            title = { Text("リンクを設定しますか？") },
            text = { Text("${pendingLink.service}\n${pendingLink.url}") },
            confirmButton = {
                TextButton(onClick = onConfirmSharedStreamingLink) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissSharedStreamingLink) {
                    Text("キャンセル")
                }
            }
        )
    }

    state.pendingBackupImport?.let { preview ->
        AlertDialog(
            onDismissRequest = onDismissBackupImport,
            title = { Text("バックアップを取り込みますか？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("現在のデータを削除して、バックアップ内容で置き換えます。")
                    Text("作成日時: ${formatBackupTimestamp(preview.exportedAt)}")
                    Text("アーティスト: ${preview.artistCount}件")
                    Text("作品: ${preview.releaseCount}件")
                    Text("サブスクリンク: ${preview.streamingLinkCount}件")
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmBackupImport) {
                    Text("取り込む")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissBackupImport) {
                    Text("キャンセル")
                }
            }
        )
    }

    browserTarget?.let { target ->
        InAppBrowserDialog(
            target = target,
            onLinkLongPressed = { url -> onBrowserLinkLongPressed(target, url) },
            onClose = onCloseBrowser
        )
    }

    Scaffold(
        modifier = modifier,
        bottomBar = {
            NavigationBar {
                bottomTabs.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = {},
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        val contentModifier = Modifier
            .padding(innerPadding)
            .fillMaxSize()
            .padding(16.dp)
        Box(modifier = contentModifier) {
            when (selectedTab) {
                AppTab.Home -> HomeContent(
                    state = state,
                    onExportBackup = onExportBackup,
                    onImportBackup = onImportBackup,
                    onShowMoreRecentReleases = { selectedTab = AppTab.New },
                    onSelectFavoriteRelease = { release ->
                        state.artists.firstOrNull { it.id == release.artistId }?.let(onSelectArtist)
                        onSelectRelease(release)
                        selectedTab = AppTab.Releases
                    },
                    onSelectRecentArtist = { artist ->
                        onSelectArtist(artist)
                        selectedTab = AppTab.Releases
                    },
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.Artists -> ArtistsContent(
                    state = state,
                    onSelectArtist = { artist ->
                        onSelectArtist(artist)
                        selectedTab = AppTab.Releases
                    },
                    onRequestUnfavoriteArtist = onRequestUnfavoriteArtist,
                    onQueueArtistRefresh = onQueueArtistRefresh,
                    onOpenAdd = { selectedTab = AppTab.Add },
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.Releases -> ReleasesContent(
                    state = state,
                    onClearSelectedArtist = onClearSelectedArtist,
                    onToggleReleaseType = onToggleReleaseType,
                    onToggleReleaseFavorite = onToggleReleaseFavorite,
                    onSelectRelease = onSelectRelease,
                    onNoStreamingLinks = onNoStreamingLinks,
                    onToggleFavoriteReleasesOnly = onToggleFavoriteReleasesOnly,
                    onStreamingLinkChange = onStreamingLinkChange,
                    onSaveStreamingLink = onSaveStreamingLink,
                    onRefreshSelectedArtistReleases = onRefreshSelectedArtistReleases,
                    onSearchStreamingLink = onSearchStreamingLink,
                    onOpenStreamingLink = onOpenStreamingLink,
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.Add -> AddReleaseContent(
                    state = state,
                    onSelectArtist = onSelectArtist,
                    onManualReleaseTitleChange = onManualReleaseTitleChange,
                    onManualReleaseTypeChange = onManualReleaseTypeChange,
                    onManualReleaseDateChange = onManualReleaseDateChange,
                    onAddManualRelease = onAddManualRelease,
                    onBack = { selectedTab = AppTab.Artists },
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.Search -> SearchContent(
                    state = state,
                    onQueryChange = onQueryChange,
                    onSearch = onSearch,
                    onAddArtist = onAddArtist,
                    onShowMoreSearchResults = onShowMoreSearchResults,
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.New -> Unit
            }

            if (selectedTab == AppTab.New) {
                NewReleasesContent(
                    state = state,
                    tabState = newTabState,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun InAppBrowserDialog(
    target: BrowserSearchTarget,
    onLinkLongPressed: (String) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${target.service} を検索") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "検索結果のリンクを長押しすると、このサービスのURLとして設定確認します。",
                    style = MaterialTheme.typography.bodySmall
                )
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(520.dp),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                1200
                            )
                            webViewClient = WebViewClient()
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            setOnLongClickListener {
                                val url = hitTestResult?.extra ?: this.url
                                if (!url.isNullOrBlank()) {
                                    onLinkLongPressed(url)
                                    true
                                } else {
                                    false
                                }
                            }
                            loadUrl(target.url)
                        }
                    },
                    update = { webView ->
                        if (webView.url == null) {
                            webView.loadUrl(target.url)
                        }
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text("閉じる")
            }
        }
    )
}

@Composable
private fun HomeContent(
    state: MusicLinkerUiState,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onShowMoreRecentReleases: () -> Unit,
    onSelectFavoriteRelease: (Release) -> Unit,
    onSelectRecentArtist: (Artist) -> Unit,
    modifier: Modifier = Modifier
) {
    var settingsMenuExpanded by remember { mutableStateOf(false) }
    val favoriteReleases = state.releases.filter { it.isFavorite }.releaseDateDescending()
    val recentReleases = state.releases.releaseDateDescending().take(5)
    val recentArtists = state.artists.sortedByDescending { it.createdAt }.take(3)
    val artistNamesById = state.artists.associate { it.id to it.name }
    val linksByReleaseId = state.streamingLinks.groupBy { it.releaseId }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("ホーム", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { settingsMenuExpanded = true }) {
                        Text("⚙", style = MaterialTheme.typography.titleLarge)
                    }
                    DropdownMenu(
                        expanded = settingsMenuExpanded,
                        onDismissRequest = { settingsMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("エクスポート") },
                            onClick = {
                                settingsMenuExpanded = false
                                onExportBackup()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("インポート") },
                            onClick = {
                                settingsMenuExpanded = false
                                onImportBackup()
                            }
                        )
                    }
                }
            }
        }
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("登録済みアーティスト: ${state.artists.size}")
                    Text("登録済み作品: ${state.releases.size}")
                    Text("お気に入り作品: ${state.releases.count { it.isFavorite }}")
                }
            }
        }
        StatusItems(state)
        item {
            Text("最近追加したアーティスト", style = MaterialTheme.typography.titleMedium)
        }
        if (recentArtists.isEmpty()) {
            item {
                Text("最近追加したアーティストはまだありません")
            }
        } else {
            items(recentArtists, key = { "recent_artist_${it.id}" }) { artist ->
                CompactArtistItem(
                    artist = artist,
                    releaseCount = state.releases.count { it.artistId == artist.id },
                    onClick = { onSelectRecentArtist(artist) }
                )
            }
        }
        item {
            Text("最近のリリース", style = MaterialTheme.typography.titleMedium)
        }
        if (recentReleases.isEmpty()) {
            item {
                Text("最近のリリースはまだありません")
            }
        } else {
            items(recentReleases, key = { "home_recent_release_${it.id}" }) { release ->
                CompactReleaseItem(
                    release = release,
                    artistName = artistNamesById[release.artistId].orEmpty(),
                    streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                    onClick = { onSelectFavoriteRelease(release) }
                )
            }
            item {
                TextButton(
                    onClick = onShowMoreRecentReleases
                ) {
                    Text("もっと見る")
                }
            }
        }
        item {
            Text("お気に入り作品", style = MaterialTheme.typography.titleMedium)
        }
        if (favoriteReleases.isEmpty()) {
            item {
                Text("お気に入り作品はまだありません")
            }
        } else {
            favoriteReleases
                .groupBy { it.indexLabel() }
                .toSortedMap(indexLabelComparator)
                .forEach { (indexLabel, releases) ->
                    item(key = "favorite_index_$indexLabel") {
                        Text(indexLabel, style = MaterialTheme.typography.titleSmall)
                    }
                    items(releases, key = { "home_favorite_${it.id}" }) { release ->
                        CompactReleaseItem(
                            release = release,
                            artistName = artistNamesById[release.artistId].orEmpty(),
                            streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                            onClick = { onSelectFavoriteRelease(release) }
                        )
                    }
                }
        }
    }
}

@Composable
private fun ArtistsContent(
    state: MusicLinkerUiState,
    onSelectArtist: (Artist) -> Unit,
    onRequestUnfavoriteArtist: (Artist) -> Unit,
    onQueueArtistRefresh: (Artist) -> Unit,
    onOpenAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("アーティスト", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.weight(1f))
                Box {
                    TextButton(onClick = { menuExpanded = true }) {
                        Text("☰")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("追加") },
                            onClick = {
                                menuExpanded = false
                                onOpenAdd()
                            }
                        )
                    }
                }
            }
        }
        StatusItems(state)
        if (state.artists.isEmpty()) {
            item {
                Text("まだ登録されていません")
            }
        } else {
            state.artists
                .groupBy { it.indexLabel() }
                .toSortedMap(indexLabelComparator)
                .forEach { (indexLabel, artists) ->
                    item(key = "artist_index_$indexLabel") {
                        Text(indexLabel, style = MaterialTheme.typography.titleSmall)
                    }
                    items(artists, key = { "artist_${it.id}" }) { artist ->
                        ArtistItem(
                            artist = artist,
                            refreshQueued = artist.id in state.queuedRefreshArtistIds,
                            refreshing = state.refreshingArtistId == artist.id,
                            onSelectArtist = onSelectArtist,
                            onRequestUnfavoriteArtist = onRequestUnfavoriteArtist,
                            onQueueArtistRefresh = onQueueArtistRefresh
                        )
                    }
                }
        }
    }
}

@Composable
private fun ReleasesContent(
    state: MusicLinkerUiState,
    onClearSelectedArtist: () -> Unit,
    onToggleReleaseType: (String) -> Unit,
    onToggleReleaseFavorite: (Release) -> Unit,
    onSelectRelease: (Release) -> Unit,
    onNoStreamingLinks: (Release) -> Unit,
    onToggleFavoriteReleasesOnly: () -> Unit,
    onStreamingLinkChange: (String, String) -> Unit,
    onSaveStreamingLink: (Release, String) -> Unit,
    onRefreshSelectedArtistReleases: () -> Unit,
    onSearchStreamingLink: (String, Release, String) -> Unit,
    onOpenStreamingLink: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val baseReleases = state.selectedArtistId?.let { state.selectedArtistReleases } ?: state.releases
    val displayedReleases = baseReleases
        .filter { !state.showFavoriteReleasesOnly || it.isFavorite }
        .releaseDateDescending()
    val releasesByType = displayedReleases.groupBy { it.releaseType }
    val artistNamesById = state.artists.associate { it.id to it.name }
    val linksByReleaseId = state.streamingLinks.groupBy { it.releaseId }
    val title = state.selectedArtistName?.let { "$it の作品" } ?: "作品"
    val selectedArtistRefreshing = state.selectedArtistId == state.refreshingArtistId
    val selectedArtistRefreshQueued = state.selectedArtistId in state.queuedRefreshArtistIds

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onToggleFavoriteReleasesOnly) {
                        Text(if (state.showFavoriteReleasesOnly) "すべて表示" else "お気に入りのみ")
                    }
                    if (state.selectedArtistId != null) {
                        Button(onClick = onClearSelectedArtist) {
                            Text("全作品")
                        }
                        Button(
                            onClick = onRefreshSelectedArtistReleases,
                            enabled = !selectedArtistRefreshing && !selectedArtistRefreshQueued
                        ) {
                            Text(
                                when {
                                    selectedArtistRefreshing -> "更新中"
                                    selectedArtistRefreshQueued -> "待機中"
                                    else -> "更新"
                                }
                            )
                        }
                    }
                }
                Text(
                    text = "発売日 新しい順",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        StatusItems(state)

        if (baseReleases.isEmpty()) {
            item {
                Text("作品がまだありません")
            }
        } else if (displayedReleases.isEmpty()) {
            item {
                Text("お気に入り作品はまだありません")
            }
        } else {
            releaseTypeSections.forEach { releaseType ->
                val releases = releasesByType[releaseType].orEmpty()
                if (releases.isNotEmpty()) {
                    item(key = "release_type_$releaseType") {
                        ReleaseTypeHeader(
                            releaseType = releaseType,
                            count = releases.size,
                            expanded = releaseType in state.expandedReleaseTypes,
                            onToggle = onToggleReleaseType
                        )
                    }

                    if (releaseType in state.expandedReleaseTypes) {
                        items(releases, key = { "release_${releaseType}_${it.id}" }) { release ->
                            ReleaseItem(
                                release = release,
                                selected = state.selectedReleaseId == release.id,
                                streamingLinks = state.selectedReleaseLinks,
                                linkDrafts = state.streamingLinkDrafts,
                                artistName = artistNamesById[release.artistId].orEmpty(),
                                streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                                onToggleFavorite = onToggleReleaseFavorite,
                                onSelectRelease = onSelectRelease,
                                onNoStreamingLinks = onNoStreamingLinks,
                                onStreamingLinkChange = onStreamingLinkChange,
                                onSaveStreamingLink = onSaveStreamingLink,
                                onSearchStreamingLink = onSearchStreamingLink,
                                onOpenStreamingLink = onOpenStreamingLink
                            )
                        }
                    }
                }
            }

            val otherReleases = displayedReleases
                .filterNot { it.releaseType in releaseTypeSections }
            if (otherReleases.isNotEmpty()) {
                item(key = "release_type_other") {
                    ReleaseTypeHeader(
                        releaseType = "other",
                        count = otherReleases.size,
                        expanded = "other" in state.expandedReleaseTypes,
                        onToggle = onToggleReleaseType
                    )
                }

                if ("other" in state.expandedReleaseTypes) {
                    items(otherReleases, key = { "release_other_${it.id}" }) { release ->
                        ReleaseItem(
                            release = release,
                            selected = state.selectedReleaseId == release.id,
                            streamingLinks = state.selectedReleaseLinks,
                            linkDrafts = state.streamingLinkDrafts,
                            artistName = artistNamesById[release.artistId].orEmpty(),
                            streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                            onToggleFavorite = onToggleReleaseFavorite,
                            onSelectRelease = onSelectRelease,
                            onNoStreamingLinks = onNoStreamingLinks,
                            onStreamingLinkChange = onStreamingLinkChange,
                            onSaveStreamingLink = onSaveStreamingLink,
                            onSearchStreamingLink = onSearchStreamingLink,
                            onOpenStreamingLink = onOpenStreamingLink
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddReleaseContent(
    state: MusicLinkerUiState,
    onSelectArtist: (Artist) -> Unit,
    onManualReleaseTitleChange: (String) -> Unit,
    onManualReleaseTypeChange: (String) -> Unit,
    onManualReleaseDateChange: (String) -> Unit,
    onAddManualRelease: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var artistsExpanded by rememberSaveable { mutableStateOf(true) }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onBack) {
                    Text("戻る")
                }
                Text("追加", style = MaterialTheme.typography.headlineMedium)
            }
        }

        StatusItems(state)

        item {
            Button(
                onClick = { artistsExpanded = !artistsExpanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (artistsExpanded) {
                        "追加先アーティストを閉じる"
                    } else {
                        state.selectedArtistName?.let { "追加先: $it" } ?: "追加先アーティストを選ぶ"
                    }
                )
            }
        }

        if (state.artists.isEmpty()) {
            item {
                Text("先に検索ページでアーティストを追加してください")
            }
        } else if (artistsExpanded) {
            state.artists
                .groupBy { it.indexLabel() }
                .toSortedMap(indexLabelComparator)
                .forEach { (indexLabel, artists) ->
                    item(key = "add_artist_index_$indexLabel") {
                        Text(indexLabel, style = MaterialTheme.typography.titleSmall)
                    }
                    items(artists, key = { "add_artist_${it.id}" }) { artist ->
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(artist.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (state.selectedArtistId == artist.id) "選択中" else "未選択",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (state.selectedArtistId == artist.id) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Button(
                                    onClick = {
                                        onSelectArtist(artist)
                                        artistsExpanded = false
                                    }
                                ) {
                                    Text("選択")
                                }
                            }
                        }
                    }
                }
        }

        item {
            ManualReleaseForm(
                title = state.manualReleaseTitle,
                releaseType = state.manualReleaseType,
                releaseDate = state.manualReleaseDate,
                selectedArtistName = state.selectedArtistName,
                enabled = state.selectedArtistId != null,
                onTitleChange = onManualReleaseTitleChange,
                onReleaseTypeChange = onManualReleaseTypeChange,
                onReleaseDateChange = onManualReleaseDateChange,
                onAdd = onAddManualRelease
            )
        }
    }
}

@Composable
private fun SearchContent(
    state: MusicLinkerUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onAddArtist: (MusicBrainzArtist) -> Unit,
    onShowMoreSearchResults: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("検索", style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    label = { Text("アーティスト名") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (!state.isSearching && state.query.isNotBlank()) {
                                onSearch()
                            }
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onSearch,
                    enabled = !state.isSearching && state.query.isNotBlank(),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text("検索")
                }
            }
        }

        StatusItems(state)

        if (state.searchResults.isNotEmpty()) {
            item {
                Text(
                    text = "検索結果 ${state.visibleSearchResults.size}/${state.searchResults.size}",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(state.visibleSearchResults, key = { "search_${it.id}" }) { artist ->
                SearchResultItem(
                    artist = artist,
                    enabled = !state.isAdding,
                    onAddArtist = onAddArtist
                )
            }
            if (state.canShowMoreSearchResults) {
                item {
                    Button(
                        onClick = onShowMoreSearchResults,
                        enabled = !state.isSearching && !state.isAdding,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("もっと見る")
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.StatusItems(state: MusicLinkerUiState) {
    state.message?.let { message ->
        item {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    if (state.isSearching || state.isAdding || state.isBackupRunning) {
        item {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun SearchResultItem(
    artist: MusicBrainzArtist,
    enabled: Boolean,
    onAddArtist: (MusicBrainzArtist) -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = listOfNotNull(artist.type, artist.country, artist.disambiguation)
                        .joinToString(" / ")
                        .ifBlank { "詳細情報なし" },
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(
                onClick = { onAddArtist(artist) },
                enabled = enabled
            ) {
                Text("追加")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistItem(
    artist: Artist,
    refreshQueued: Boolean,
    refreshing: Boolean,
    onSelectArtist: (Artist) -> Unit,
    onRequestUnfavoriteArtist: (Artist) -> Unit,
    onQueueArtistRefresh: (Artist) -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onSelectArtist(artist) },
                onLongClick = { onRequestUnfavoriteArtist(artist) }
            )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = { onSelectArtist(artist) }) {
                    Text("作品")
                }
                OutlinedButton(
                    onClick = { onQueueArtistRefresh(artist) },
                    enabled = artist.musicBrainzId != null && !refreshQueued && !refreshing
                ) {
                    Text(
                        when {
                            refreshing -> "更新中"
                            refreshQueued -> "待機中"
                            else -> "更新"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReleaseTypeHeader(
    releaseType: String,
    count: Int,
    expanded: Boolean,
    onToggle: (String) -> Unit
) {
    Button(
        onClick = { onToggle(releaseType) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("${if (expanded) "閉じる" else "開く"} ${releaseType.label()} ($count)")
    }
}

@Composable
private fun ManualReleaseForm(
    title: String,
    releaseType: String,
    releaseDate: String,
    selectedArtistName: String?,
    enabled: Boolean,
    onTitleChange: (String) -> Unit,
    onReleaseTypeChange: (String) -> Unit,
    onReleaseDateChange: (String) -> Unit,
    onAdd: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("手動作品追加", style = MaterialTheme.typography.titleSmall)
            Text(
                text = selectedArtistName?.let { "追加先: $it" } ?: "追加先アーティストを選択してください",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                label = { Text("作品名") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                releaseTypeSections.forEach { type ->
                    Button(
                        onClick = { onReleaseTypeChange(type) },
                        enabled = enabled
                    ) {
                        Text(if (releaseType == type) "✓ ${type.label()}" else type.label())
                    }
                }
            }
            OutlinedTextField(
                value = releaseDate,
                onValueChange = onReleaseDateChange,
                label = { Text("発売日 YYYY-MM-DD") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = onAdd,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("追加")
            }
        }
    }
}

@Composable
private fun NewReleasesContent(
    state: MusicLinkerUiState,
    tabState: NewTabState,
    modifier: Modifier = Modifier
) {
    val selectedNewSource = tabState.selectedSource
    val isLoading = tabState.isLoading

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("New", style = MaterialTheme.typography.headlineMedium)
        Text(
            text = "新着ページを切り替えて確認できます。",
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NewSource.entries.forEach { source ->
                val selected = selectedNewSource == source
                val onClick = {
                    if (selected) {
                        tabState.webView?.reload()
                        tabState.isLoading = true
                    } else {
                        tabState.selectedSource = source
                    }
                }
                if (selected) {
                    Button(onClick = onClick) {
                        Text(source.label)
                    }
                } else {
                    OutlinedButton(onClick = onClick) {
                        Text(source.label)
                    }
                }
            }
        }
        if (state.message != null) {
            Text(
                text = state.message.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            NewSourceWebView(
                source = selectedNewSource,
                savedState = tabState.savedStates[selectedNewSource],
                onCreated = { tabState.webView = it },
                onLoadingChanged = { tabState.isLoading = it },
                onSaveState = { tabState.savedStates[selectedNewSource] = it }
            )
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun NewSourceWebView(
    source: NewSource,
    savedState: Bundle?,
    onCreated: (WebView) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    onSaveState: (Bundle) -> Unit
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        onLoadingChanged(true)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        onLoadingChanged(false)
                    }
                }
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                onCreated(this)
                val restored = savedState?.let { restoreState(it) } != null
                if (!restored) {
                    loadUrl(source.url)
                }
            }
        },
        update = { webView ->
            onCreated(webView)
            if (webView.url != source.url) {
                webView.loadUrl(source.url)
            }
            onSaveState(Bundle().also { webView.saveState(it) })
        }
    )
}

private class NewTabState {
    var selectedSource by mutableStateOf(NewSource.YouTubeMusic)
    var webView by mutableStateOf<WebView?>(null)
    var isLoading by mutableStateOf(true)
    val savedStates = mutableMapOf<NewSource, Bundle?>()
}

@Composable
private fun CompactArtistItem(
    artist: Artist,
    releaseCount: Int,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(artist.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "作品: ${releaseCount}件",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = "作品を見る",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun CompactReleaseItem(
    release: Release,
    artistName: String,
    streamingLinkCount: Int,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CoverArtThumbnail(release = release)
            Column(modifier = Modifier.weight(1f)) {
                Text(release.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = listOfNotNull(artistName.ifBlank { null }, release.releaseType.label(), release.releaseDate)
                        .joinToString(" / "),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = if (streamingLinkCount > 0) {
                        "リンク登録済み: ${streamingLinkCount}件"
                    } else {
                        "リンク未登録"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (streamingLinkCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
        }
    }
}

@Composable
private fun CoverArtThumbnail(release: Release) {
    CoverArtThumbnail(
        release = release,
        modifier = Modifier
    )
}

@Composable
private fun CoverArtThumbnail(
    release: Release,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(release.musicBrainzId) { mutableStateOf<Bitmap?>(null) }
    var loaded by remember(release.musicBrainzId) { mutableStateOf(false) }
    val coverUrl = release.musicBrainzId?.let {
        "https://coverartarchive.org/release-group/$it/front-250"
    }

    LaunchedEffect(coverUrl) {
        bitmap = null
        loaded = false
        if (coverUrl != null) {
            bitmap = loadBitmap(
                url = coverUrl,
                cacheDirectory = File(context.cacheDir, COVER_ART_CACHE_DIR)
            )
        }
        loaded = true
    }

    Box(
        modifier = modifier
            .size(64.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = if (loaded) "No Image" else "Loading",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
    }
}

@Composable
private fun ReleaseItem(
    release: Release,
    selected: Boolean,
    streamingLinks: List<StreamingLink>,
    linkDrafts: Map<String, String>,
    artistName: String,
    streamingLinkCount: Int,
    onToggleFavorite: (Release) -> Unit,
    onSelectRelease: (Release) -> Unit,
    onNoStreamingLinks: (Release) -> Unit,
    onStreamingLinkChange: (String, String) -> Unit,
    onSaveStreamingLink: (Release, String) -> Unit,
    onSearchStreamingLink: (String, Release, String) -> Unit,
    onOpenStreamingLink: (String) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var showLinkEditor by remember(release.id) { mutableStateOf(false) }
    val primaryTextColor = if (selected) selectedReleaseContent else MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = if (selected) selectedReleaseSecondaryContent else MaterialTheme.colorScheme.onSurfaceVariant
    val accentTextColor = if (selected) selectedReleaseAccentContent else MaterialTheme.colorScheme.primary
    val warningTextColor = if (selected) selectedReleaseWarningContent else MaterialTheme.colorScheme.error

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                selectedReleaseBackground
            } else {
                MaterialTheme.colorScheme.surface
            },
            contentColor = if (selected) {
                selectedReleaseContent
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        ),
        border = if (selected) {
            BorderStroke(2.dp, selectedReleaseBorder)
        } else {
            null
        }
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CoverArtThumbnail(
                    release = release,
                    modifier = Modifier.clickable { onSelectRelease(release) }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = release.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = primaryTextColor,
                        modifier = Modifier.clickable { onSelectRelease(release) }
                    )
                    Text(
                        text = if (selected) "展開中" else "タップで詳細",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) accentTextColor else secondaryTextColor
                    )
                    Text(
                        text = listOfNotNull(artistName.ifBlank { null }, release.releaseType.label(), release.releaseDate)
                            .joinToString(" / "),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor
                    )
                    Text(
                        text = if (streamingLinkCount > 0) {
                            "リンク登録済み: ${streamingLinkCount}件"
                        } else {
                            "リンク未登録"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (streamingLinkCount > 0) {
                            accentTextColor
                        } else {
                            warningTextColor
                        }
                    )
                }
                Button(
                    onClick = { onToggleFavorite(release) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (release.isFavorite) {
                            favoriteOnButtonContainer
                        } else {
                            favoriteOffButtonContainer
                        },
                        contentColor = if (release.isFavorite) {
                            favoriteOnButtonContent
                        } else {
                            favoriteOffButtonContent
                        }
                    )
                ) {
                    Text(if (release.isFavorite) "お気に入り済み" else "お気に入り")
                }
            }

            if (selected) {
                val linksByService = streamingLinks.associateBy { it.service }
                val savedLinks = streamingServices.mapNotNull { linksByService[it] }
                if (savedLinks.isEmpty()) {
                    Text(
                        text = "サブスクリンク未登録",
                        style = MaterialTheme.typography.bodySmall,
                        color = warningTextColor
                    )
                } else {
                    savedLinks.forEach { link ->
                        Button(
                            onClick = { onOpenStreamingLink(link.url) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${link.service} を開く")
                        }
                    }
                }

                OutlinedButton(
                    onClick = { showLinkEditor = !showLinkEditor },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (showLinkEditor) "リンク入力を閉じる" else "リンクを編集")
                }

                if (showLinkEditor) {
                    Text(
                        text = "サブスクリンク入力",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor
                    )
                    streamingServices.forEach { service ->
                        val currentUrl = linkDrafts[service] ?: linksByService[service]?.url.orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = currentUrl,
                                onValueChange = { onStreamingLinkChange(service, it) },
                                label = { Text(service) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onSearchStreamingLink(artistName, release, service) }) {
                                    Text("検索")
                                }
                                Button(
                                    onClick = {
                                        clipboardManager.getText()?.text?.let {
                                            onStreamingLinkChange(service, it)
                                        }
                                    }
                                ) {
                                    Text("貼付")
                                }
                                Button(onClick = { onSaveStreamingLink(release, service) }) {
                                    Text("保存")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class AppTab(val label: String) {
    Home("Home"),
    Artists("Artists"),
    Releases("Releases"),
    New("New"),
    Add("Add"),
    Search("Search")
}

private enum class NewSource(val label: String, val url: String) {
    OriconAlbum("ORICON", "https://www.oricon.co.jp/release/album/jp/"),
    YouTubeMusic("YouTube Music", "https://music.youtube.com/new_releases/albums"),
    AmazonMusic("Amazon", "https://www.amazon.co.jp/gp/new-releases/music/569170/")
}

private val bottomTabs = listOf(
    AppTab.Home,
    AppTab.Artists,
    AppTab.Releases,
    AppTab.New,
    AppTab.Search
)

data class BrowserSearchTarget(
    val releaseId: Int,
    val service: String,
    val url: String
)

private fun String.label(): String =
    when (this) {
        "album" -> "アルバム"
        "single" -> "シングル"
        "ep" -> "EP"
        "compilation" -> "コンピレーション"
        "other" -> "その他"
        else -> this
    }

private val releaseTypeSections = listOf("album", "single", "ep", "compilation")

private val streamingServices = listOf("Amazon Music", "YouTube Music", "Apple Music", "Spotify")

private val selectedReleaseBackground = Color(0xFFEAF4FF)
private val selectedReleaseBorder = Color(0xFF6FA8DC)
private val selectedReleaseContent = Color(0xFF102A43)
private val selectedReleaseSecondaryContent = Color(0xFF486581)
private val selectedReleaseAccentContent = Color(0xFF0B5CAD)
private val selectedReleaseWarningContent = Color(0xFF9A3412)

private val favoriteOffButtonContainer = Color(0xFF5B6EE1)
private val favoriteOffButtonContent = Color.White
private val favoriteOnButtonContainer = Color(0xFF2E7D32)
private val favoriteOnButtonContent = Color.White

private fun serviceSearchUrl(service: String, query: String): String =
    when (service) {
        "Amazon Music" -> Uri.Builder()
            .scheme("https")
            .authority("music.amazon.co.jp")
            .path("search/$query")
            .build()
            .toString()

        "YouTube Music" -> Uri.Builder()
            .scheme("https")
            .authority("music.youtube.com")
            .path("search")
            .appendQueryParameter("q", query)
            .build()
            .toString()

        "Apple Music" -> Uri.Builder()
            .scheme("https")
            .authority("music.apple.com")
            .path("jp/search")
            .appendQueryParameter("term", query)
            .build()
            .toString()

        "Spotify" -> Uri.Builder()
            .scheme("https")
            .authority("open.spotify.com")
            .path("search/$query")
            .build()
            .toString()

        else -> Uri.Builder()
            .scheme("https")
            .authority("www.google.com")
            .path("search")
            .appendQueryParameter("q", "$query $service")
            .build()
            .toString()
    }

private fun String.extractFirstUrl(): String? =
    Regex("""https?://\S+""")
        .find(this)
        ?.value
        ?.trimEnd(')', ']', '}', '>', '.', ',', '、', '。')

private suspend fun loadBitmap(url: String, cacheDirectory: File): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            if (!cacheDirectory.exists()) {
                cacheDirectory.mkdirs()
            }

            val cacheFile = File(cacheDirectory, "${url.sha256()}.img")
            if (cacheFile.exists() && cacheFile.length() > 0) {
                return@runCatching BitmapFactory.decodeFile(cacheFile.absolutePath)
            }

            URL(url).openStream().use { input ->
                cacheFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            BitmapFactory.decodeFile(cacheFile.absolutePath)
        }.getOrNull()
    }

private suspend fun writeTextToUri(
    contentResolver: ContentResolver,
    uri: Uri,
    text: String
) {
    withContext(Dispatchers.IO) {
        contentResolver.openOutputStream(uri)?.use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
        } ?: error("保存先を開けませんでした")
    }
}

private suspend fun readTextFromUri(
    contentResolver: ContentResolver,
    uri: Uri
): String =
    withContext(Dispatchers.IO) {
        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
            reader.readText()
        } ?: error("ファイルを開けませんでした")
    }

private fun String.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray())
    return digest.joinToString("") { byte ->
        "%02x".format(byte)
    }
}

private const val COVER_ART_CACHE_DIR = "cover_art"

private fun List<Release>.releaseDateDescending(): List<Release> =
    sortedWith(
        compareByDescending<Release> { it.releaseDate.orEmpty() }
            .thenBy { it.title.lowercase() }
    )

private fun Artist.indexLabel(): String = name.indexLabel()

private fun Release.indexLabel(): String = title.indexLabel()

private fun String.indexLabel(): String {
    val first = trim().firstOrNull() ?: return "その他"
    val lower = first.lowercaseChar()
    return when {
        lower in 'a'..'z' -> lower.toString()
        first in 'ぁ'..'ん' -> first.toString()
        first in 'ァ'..'ン' -> (first.code - 0x60).toChar().toString()
        else -> "その他"
    }
}

private val indexLabelComparator = Comparator<String> { left, right ->
    val leftRank = indexLabelRank(left)
    val rightRank = indexLabelRank(right)
    if (leftRank != rightRank) {
        leftRank - rightRank
    } else {
        left.compareTo(right)
    }
}

private fun indexLabelRank(label: String): Int =
    when {
        label.length == 1 && label[0] in 'a'..'z' -> 0
        label.length == 1 && label[0] in 'ぁ'..'ん' -> 1
        else -> 2
    }

@Preview(showBackground = true)
@Composable
fun MusicLinkerScreenPreview() {
    Android_music_linkerTheme {
        MusicLinkerScreen(
            state = MusicLinkerUiState(
                artists = listOf(Artist(id = 1, name = "Sample Artist", isFavorite = true)),
                query = "sample"
            ),
            onQueryChange = {},
            onSearch = {},
            onAddArtist = {},
            onShowMoreSearchResults = {},
            onSelectArtist = {},
            onRequestUnfavoriteArtist = {},
            onClearSelectedArtist = {},
            onToggleReleaseType = {},
            onToggleReleaseFavorite = {},
            onSelectRelease = {},
            onNoStreamingLinks = {},
            onToggleFavoriteReleasesOnly = {},
            onStreamingLinkChange = { _, _ -> },
            onSaveStreamingLink = { _, _ -> },
            onRefreshSelectedArtistReleases = {},
            onQueueArtistRefresh = {},
            onManualReleaseTitleChange = {},
            onManualReleaseTypeChange = {},
            onManualReleaseDateChange = {},
            onAddManualRelease = {},
            onExportBackup = {},
            onImportBackup = {},
            onSearchStreamingLink = { _, _, _ -> },
            browserTarget = null,
            onBrowserLinkLongPressed = { _, _ -> },
            onCloseBrowser = {},
            onOpenStreamingLink = {},
            onConfirmUnfavoriteArtist = {},
            onDismissUnfavoriteArtist = {},
            onConfirmSharedStreamingLink = {},
            onDismissSharedStreamingLink = {},
            onConfirmBackupImport = {},
            onDismissBackupImport = {}
        )
    }
}

private const val PENDING_STREAMING_LINK_PREFS = "pending_streaming_link"
private const val PENDING_RELEASE_ID = "release_id"
private const val PENDING_SERVICE = "service"
