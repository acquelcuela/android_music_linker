package com.kaeru.android_music_linker

import android.content.ContentResolver
import android.content.SharedPreferences
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.consumeAllChanges
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import com.kaeru.android_music_linker.data.backup.MusicLinkerBackupRepository
import com.kaeru.android_music_linker.data.local.AppDatabase
import com.kaeru.android_music_linker.data.local.entity.Artist
import com.kaeru.android_music_linker.data.local.entity.Release
import com.kaeru.android_music_linker.data.local.entity.ReleaseStatus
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.net.URL
import kotlin.math.abs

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
            var streamingServiceOrder by remember {
                mutableStateOf(loadStreamingServiceOrder(context))
            }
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
                    onUpdateArtistVocalKey = viewModel::updateArtistVocalKey,
                    onRequestUnfavoriteArtist = viewModel::requestUnfavoriteArtist,
                    onToggleReleaseType = viewModel::toggleReleaseType,
                    onCycleReleaseStatus = viewModel::cycleReleaseStatus,
                    onTogglePin = viewModel::toggleReleasePinned,
                    onSelectRelease = viewModel::selectRelease,
                    onNoStreamingLinks = viewModel::showNoStreamingLinksMessage,
                    onSetReleaseStatusFilter = viewModel::setReleaseStatusFilter,
                    onSetHomeReleaseStatusFilter = viewModel::setHomeReleaseStatusFilter,
                    onStreamingLinkChange = viewModel::updateStreamingLinkDraft,
                    onSaveStreamingLink = viewModel::saveStreamingLink,
                    onRefreshSelectedArtistReleases = viewModel::refreshSelectedArtistReleases,
                    onClearSelectedArtist = viewModel::clearSelectedArtist,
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
                    streamingServiceOrder = streamingServiceOrder,
                    onStreamingServiceOrderChange = { newOrder ->
                        streamingServiceOrder = newOrder
                        saveStreamingServiceOrder(context, newOrder)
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
    onUpdateArtistVocalKey: (Artist, String?) -> Unit,
    onRequestUnfavoriteArtist: (Artist) -> Unit,
    onToggleReleaseType: (String) -> Unit,
    onCycleReleaseStatus: (Release) -> Unit,
    onTogglePin: (Release) -> Unit,
    onSelectRelease: (Release) -> Unit,
    onNoStreamingLinks: (Release) -> Unit,
    onSetReleaseStatusFilter: (String?) -> Unit,
    onSetHomeReleaseStatusFilter: (String) -> Unit,
    onStreamingLinkChange: (String, String) -> Unit,
    onSaveStreamingLink: (Release, String) -> Unit,
    onRefreshSelectedArtistReleases: () -> Unit,
    onClearSelectedArtist: () -> Unit,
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
    streamingServiceOrder: List<String>,
    onStreamingServiceOrderChange: (List<String>) -> Unit,
    onConfirmUnfavoriteArtist: () -> Unit,
    onDismissUnfavoriteArtist: () -> Unit,
    onConfirmSharedStreamingLink: () -> Unit,
    onDismissSharedStreamingLink: () -> Unit,
    onConfirmBackupImport: () -> Unit,
    onDismissBackupImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.Home) }
    var randomRefreshKey by rememberSaveable { mutableStateOf(0) }
    val newTabState = remember { NewTabState() }
    BackHandler(enabled = selectedTab == AppTab.Add) {
        selectedTab = AppTab.Artists
    }
    BackHandler(enabled = selectedTab == AppTab.AddArtist) {
        selectedTab = AppTab.Home
    }
    BackHandler(enabled = selectedTab == AppTab.StreamingOrder) {
        selectedTab = AppTab.Home
    }
    BackHandler(enabled = selectedTab == AppTab.New) {
        selectedTab = AppTab.Home
    }
    val navigateToRelease: (Release) -> Unit = { release ->
        state.artists.firstOrNull { it.id == release.artistId }?.let(onSelectArtist)
        onSelectRelease(release)
        selectedTab = AppTab.Releases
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
                        onClick = {
                            if (tab == AppTab.Random) {
                                randomRefreshKey++
                            }
                            selectedTab = tab
                        },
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
                    onOpenAddArtist = { selectedTab = AppTab.AddArtist },
                    onOpenStreamingServiceOrder = { selectedTab = AppTab.StreamingOrder },
                    onOpenNew = { selectedTab = AppTab.New },
                    onSelectRelease = navigateToRelease,
                    onSelectRecentArtist = { artist ->
                        onSelectArtist(artist)
                        selectedTab = AppTab.Releases
                    },
                    onSetHomeReleaseStatusFilter = onSetHomeReleaseStatusFilter,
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
                    onUpdateArtistVocalKey = onUpdateArtistVocalKey,
                    onToggleReleaseType = onToggleReleaseType,
                    onCycleReleaseStatus = onCycleReleaseStatus,
                    onTogglePin = onTogglePin,
                    onSelectRelease = onSelectRelease,
                    onNoStreamingLinks = onNoStreamingLinks,
                    onSetReleaseStatusFilter = onSetReleaseStatusFilter,
                    onStreamingLinkChange = onStreamingLinkChange,
                    onSaveStreamingLink = onSaveStreamingLink,
                    onRefreshSelectedArtistReleases = onRefreshSelectedArtistReleases,
                    onSearchStreamingLink = onSearchStreamingLink,
                    onOpenStreamingLink = onOpenStreamingLink,
                    onClearSelectedArtist = onClearSelectedArtist,
                    streamingServiceOrder = streamingServiceOrder,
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

                AppTab.AddArtist -> AddArtistContent(
                    state = state,
                    onQueryChange = onQueryChange,
                    onSearch = onSearch,
                    onAddArtist = onAddArtist,
                    onShowMoreSearchResults = onShowMoreSearchResults,
                    onBack = { selectedTab = AppTab.Home },
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.Random -> RandomContent(
                    state = state,
                    refreshKey = randomRefreshKey,
                    streamingServiceOrder = streamingServiceOrder,
                    onOpenStreamingLink = onOpenStreamingLink,
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.StreamingOrder -> StreamingServiceOrderContent(
                    order = streamingServiceOrder,
                    onOrderChange = onStreamingServiceOrderChange,
                    onBack = { selectedTab = AppTab.Home },
                    modifier = Modifier.fillMaxSize()
                )

                AppTab.Later -> LaterContent(
                    state = state,
                    onTogglePin = onTogglePin,
                    streamingServiceOrder = streamingServiceOrder,
                    onOpenStreamingLink = onOpenStreamingLink,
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
    onOpenAddArtist: () -> Unit,
    onOpenStreamingServiceOrder: () -> Unit,
    onOpenNew: () -> Unit,
    onSelectRelease: (Release) -> Unit,
    onSelectRecentArtist: (Artist) -> Unit,
    onSetHomeReleaseStatusFilter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var settingsMenuExpanded by remember { mutableStateOf(false) }
    val favoriteReleases = state.releases
        .filter { it.status == state.homeReleaseStatusFilter }
        .releaseDateDescending()
    val recentArtists = state.artists.sortedByDescending { it.createdAt }.take(3)
    val latestLinkUpdateByReleaseId = state.streamingLinks
        .groupBy { it.releaseId }
        .mapValues { (_, links) -> links.maxOf { it.updatedAt } }
    val recentAlbums = state.releases
        .filter { it.id in latestLinkUpdateByReleaseId }
        .sortedByDescending { latestLinkUpdateByReleaseId[it.id] }
        .take(5)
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
                Button(onClick = onOpenAddArtist) {
                    Text("アーティスト追加")
                }
                Spacer(modifier = Modifier.size(8.dp))
                Button(onClick = onOpenNew) {
                    Text("New")
                }
                Spacer(modifier = Modifier.size(8.dp))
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
                        DropdownMenuItem(
                            text = { Text("サブスクURL順序") },
                            onClick = {
                                settingsMenuExpanded = false
                                onOpenStreamingServiceOrder()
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
                    Text("お気に入り作品: ${state.releases.count { it.status == ReleaseStatus.FAVORITE }}")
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
            Text("最近追加したアルバム", style = MaterialTheme.typography.titleMedium)
        }
        if (recentAlbums.isEmpty()) {
            item {
                Text("最近追加したアルバムはまだありません")
            }
        } else {
            items(recentAlbums, key = { "recent_album_${it.id}" }) { release ->
                CompactReleaseItem(
                    release = release,
                    artistName = artistNamesById[release.artistId].orEmpty(),
                    streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                    onClick = { onSelectRelease(release) }
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("作品", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.weight(1f))
                ReleaseStatusDropdown(
                    value = state.homeReleaseStatusFilter,
                    onValueChange = onSetHomeReleaseStatusFilter,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (favoriteReleases.isEmpty()) {
            item {
                Text("${state.homeReleaseStatusFilter.statusLabel()}の作品はまだありません")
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
                            onClick = { onSelectRelease(release) }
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
    var vocalKeyFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val vocalKeyFilterOptions = state.artists
        .mapNotNull { it.vocalKey }
        .distinct()
        .sorted()
    val filteredArtists = state.artists.filter {
        vocalKeyFilter == null || it.vocalKey == vocalKeyFilter
    }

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
        item {
            VocalKeyDropdown(
                value = vocalKeyFilter,
                onValueChange = { vocalKeyFilter = it },
                label = "絞り込み",
                nullLabel = "すべて",
                options = vocalKeyFilterOptions,
                modifier = Modifier.fillMaxWidth()
            )
        }
        StatusItems(state)
        if (filteredArtists.isEmpty()) {
            item {
                Text(
                    if (state.artists.isEmpty()) {
                        "まだ登録されていません"
                    } else {
                        "該当するアーティストがありません"
                    }
                )
            }
        } else {
            filteredArtists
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
    onUpdateArtistVocalKey: (Artist, String?) -> Unit,
    onToggleReleaseType: (String) -> Unit,
    onCycleReleaseStatus: (Release) -> Unit,
    onTogglePin: (Release) -> Unit,
    onSelectRelease: (Release) -> Unit,
    onNoStreamingLinks: (Release) -> Unit,
    onSetReleaseStatusFilter: (String?) -> Unit,
    onStreamingLinkChange: (String, String) -> Unit,
    onSaveStreamingLink: (Release, String) -> Unit,
    onRefreshSelectedArtistReleases: () -> Unit,
    onSearchStreamingLink: (String, Release, String) -> Unit,
    onOpenStreamingLink: (String) -> Unit,
    onClearSelectedArtist: () -> Unit,
    streamingServiceOrder: List<String>,
    modifier: Modifier = Modifier
) {
    val baseReleases = state.selectedArtistId?.let { state.selectedArtistReleases } ?: state.releases
    val displayedReleases = baseReleases
        .filter { state.releaseStatusFilter == null || it.status == state.releaseStatusFilter }
        .releaseDateDescending()
    val releasesByType = displayedReleases.groupBy { it.releaseType }
    val artistNamesById = state.artists.associate { it.id to it.name }
    val linksByReleaseId = state.streamingLinks.groupBy { it.releaseId }
    val title = state.selectedArtistName?.let { "$it の作品" } ?: "作品"
    val selectedArtist = state.artists.firstOrNull { it.id == state.selectedArtistId }
    val selectedArtistRefreshing = state.selectedArtistId == state.refreshingArtistId
    val selectedArtistRefreshQueued = state.selectedArtistId in state.queuedRefreshArtistIds

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title, style = MaterialTheme.typography.headlineMedium)
                    if (selectedArtist != null) {
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearSelectedArtist) {
                            Text("絞り込み解除")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReleaseStatusFilterDropdown(
                        value = state.releaseStatusFilter,
                        onValueChange = onSetReleaseStatusFilter,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedArtist != null) {
                        VocalKeyDropdown(
                            value = selectedArtist.vocalKey,
                            onValueChange = { onUpdateArtistVocalKey(selectedArtist, it) },
                            label = "キー",
                            nullLabel = "未設定",
                            modifier = Modifier.weight(1f)
                        )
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
                Text("該当する作品はまだありません")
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
                                onCycleStatus = onCycleReleaseStatus,
                                onTogglePin = onTogglePin,
                                onSelectRelease = onSelectRelease,
                                onNoStreamingLinks = onNoStreamingLinks,
                                onStreamingLinkChange = onStreamingLinkChange,
                                onSaveStreamingLink = onSaveStreamingLink,
                                onSearchStreamingLink = onSearchStreamingLink,
                                onOpenStreamingLink = onOpenStreamingLink,
                                streamingServiceOrder = streamingServiceOrder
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
                            onCycleStatus = onCycleReleaseStatus,
                            onTogglePin = onTogglePin,
                            onSelectRelease = onSelectRelease,
                            onNoStreamingLinks = onNoStreamingLinks,
                            onStreamingLinkChange = onStreamingLinkChange,
                            onSaveStreamingLink = onSaveStreamingLink,
                            onSearchStreamingLink = onSearchStreamingLink,
                            onOpenStreamingLink = onOpenStreamingLink,
                            streamingServiceOrder = streamingServiceOrder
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
private fun AddArtistContent(
    state: MusicLinkerUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onAddArtist: (MusicBrainzArtist) -> Unit,
    onShowMoreSearchResults: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("アーティスト追加", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onBack) {
                    Text("戻る")
                }
            }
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

@Composable
private fun RandomContent(
    state: MusicLinkerUiState,
    refreshKey: Int,
    streamingServiceOrder: List<String>,
    onOpenStreamingLink: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val favoriteReleases = state.releases.filter { it.status == ReleaseStatus.FAVORITE }
    val favoriteReleaseIds = favoriteReleases.map { it.id }
    val randomReleases = remember(refreshKey, favoriteReleaseIds) {
        favoriteReleases.shuffled().take(5)
    }
    val artistNamesById = state.artists.associate { it.id to it.name }
    val linksByReleaseId = state.streamingLinks.groupBy { it.releaseId }
    var pendingReleaseForPlayback by remember { mutableStateOf<Release?>(null) }
    var pendingPlaybackLinks by remember { mutableStateOf<List<StreamingLink>>(emptyList()) }

    fun openRelease(release: Release) {
        val orderedLinks = linksByReleaseId[release.id]
            .orEmpty()
            .sortedBy { link ->
                streamingServiceOrder.indexOf(link.service).let { if (it >= 0) it else Int.MAX_VALUE }
            }
        when (orderedLinks.size) {
            0 -> {
                pendingPlaybackLinks = emptyList()
                pendingReleaseForPlayback = release
            }
            1 -> {
                pendingPlaybackLinks = emptyList()
                pendingReleaseForPlayback = null
                onOpenStreamingLink(orderedLinks.first().url)
            }
            else -> {
                pendingReleaseForPlayback = release
                pendingPlaybackLinks = orderedLinks
            }
        }
    }

    pendingReleaseForPlayback?.let { release ->
        if (pendingPlaybackLinks.isEmpty()) {
            AlertDialog(
                onDismissRequest = { pendingReleaseForPlayback = null },
                title = { Text("サブスクURL未登録") },
                text = { Text("${release.title} に再生可能なサブスクURLがありません。") },
                confirmButton = {
                    TextButton(onClick = { pendingReleaseForPlayback = null }) {
                        Text("閉じる")
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = {
                    pendingReleaseForPlayback = null
                    pendingPlaybackLinks = emptyList()
                },
                title = { Text(release.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("再生先を選んでください")
                        pendingPlaybackLinks.forEach { link ->
                            Button(
                                onClick = {
                                    onOpenStreamingLink(link.url)
                                    pendingReleaseForPlayback = null
                                    pendingPlaybackLinks = emptyList()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(link.service)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingReleaseForPlayback = null
                        pendingPlaybackLinks = emptyList()
                    }) {
                        Text("閉じる")
                    }
                }
            )
        }
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Random", style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Text(
                text = "お気に入り済みの作品からランダムに5件表示しています",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        StatusItems(state)

        if (randomReleases.isEmpty()) {
            item {
                Text("お気に入り作品はまだありません")
            }
        } else {
            items(randomReleases, key = { "random_${it.id}" }) { release ->
                CompactReleaseItem(
                    release = release,
                    artistName = artistNamesById[release.artistId].orEmpty(),
                    streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                    onClick = {
                        openRelease(release)
                    }
                )
            }
        }
    }
}

@Composable
private fun LaterContent(
    state: MusicLinkerUiState,
    onTogglePin: (Release) -> Unit,
    streamingServiceOrder: List<String>,
    onOpenStreamingLink: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pinnedReleases = state.releases.filter { it.isPinned }.releaseDateDescending()
    val artistNamesById = state.artists.associate { it.id to it.name }
    val linksByReleaseId = state.streamingLinks.groupBy { it.releaseId }
    val scope = rememberCoroutineScope()
    val pendingRemovalJobs = remember { mutableStateMapOf<Int, Job>() }
    var pendingReleaseForPlayback by remember { mutableStateOf<Release?>(null) }
    var pendingPlaybackLinks by remember { mutableStateOf<List<StreamingLink>>(emptyList()) }

    fun requestRemoval(release: Release) {
        pendingRemovalJobs[release.id]?.cancel()
        pendingRemovalJobs[release.id] = scope.launch {
            delay(3_000)
            onTogglePin(release)
            pendingRemovalJobs.remove(release.id)
        }
    }

    fun cancelRemoval(releaseId: Int) {
        pendingRemovalJobs[releaseId]?.cancel()
        pendingRemovalJobs.remove(releaseId)
    }

    fun openRelease(release: Release) {
        val orderedLinks = linksByReleaseId[release.id]
            .orEmpty()
            .sortedBy { link ->
                streamingServiceOrder.indexOf(link.service).let { if (it >= 0) it else Int.MAX_VALUE }
            }
        when (orderedLinks.size) {
            0 -> {
                pendingPlaybackLinks = emptyList()
                pendingReleaseForPlayback = release
            }
            1 -> {
                pendingPlaybackLinks = emptyList()
                pendingReleaseForPlayback = null
                onOpenStreamingLink(orderedLinks.first().url)
            }
            else -> {
                pendingReleaseForPlayback = release
                pendingPlaybackLinks = orderedLinks
            }
        }
    }

    pendingReleaseForPlayback?.let { release ->
        if (pendingPlaybackLinks.isEmpty()) {
            AlertDialog(
                onDismissRequest = { pendingReleaseForPlayback = null },
                title = { Text("サブスクURL未登録") },
                text = { Text("${release.title} に再生可能なサブスクURLがありません。") },
                confirmButton = {
                    TextButton(onClick = { pendingReleaseForPlayback = null }) {
                        Text("閉じる")
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = {
                    pendingReleaseForPlayback = null
                    pendingPlaybackLinks = emptyList()
                },
                title = { Text(release.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("再生先を選んでください")
                        pendingPlaybackLinks.forEach { link ->
                            Button(
                                onClick = {
                                    onOpenStreamingLink(link.url)
                                    pendingReleaseForPlayback = null
                                    pendingPlaybackLinks = emptyList()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(link.service)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingReleaseForPlayback = null
                        pendingPlaybackLinks = emptyList()
                    }) {
                        Text("閉じる")
                    }
                }
            )
        }
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Later", style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Text(
                text = "タップでサブスクアプリを開きます",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        StatusItems(state)

        if (pinnedReleases.isEmpty()) {
            item {
                Text("「後で聞く」に追加した作品はまだありません")
            }
        } else {
            pinnedReleases
                .groupBy { it.indexLabel() }
                .toSortedMap(indexLabelComparator)
                .forEach { (indexLabel, releases) ->
                    item(key = "later_index_$indexLabel") {
                        Text(indexLabel, style = MaterialTheme.typography.titleSmall)
                    }
                    items(releases, key = { "later_${it.id}" }) { release ->
                        val pendingRemoval = release.id in pendingRemovalJobs
                        CompactReleaseItem(
                            release = release,
                            artistName = artistNamesById[release.artistId].orEmpty(),
                            streamingLinkCount = linksByReleaseId[release.id].orEmpty().size,
                            onClick = { openRelease(release) },
                            trailingContent = {
                                if (pendingRemoval) {
                                    OutlinedButton(onClick = { cancelRemoval(release.id) }) {
                                        Text("元に戻す")
                                    }
                                } else {
                                    Button(
                                        onClick = { requestRemoval(release) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = pinnedOnButtonContainer,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Text("解除")
                                    }
                                }
                            }
                        )
                    }
                }
        }
    }
}

@Composable
private fun StreamingServiceOrderContent(
    order: List<String>,
    onOrderChange: (List<String>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val normalizedOrder = order.normalizedStreamingServiceOrder()

    fun moveItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val mutableOrder = normalizedOrder.toMutableList()
        val item = mutableOrder.removeAt(fromIndex)
        mutableOrder.add(toIndex, item)
        onOrderChange(mutableOrder)
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("サブスクURL順序", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onBack) {
                    Text("戻る")
                }
            }
        }
        item {
            Text(
                text = "長押しして上下にドラッグすると、入力欄と保存済みリンクの表示順が変わります。",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        item {
            TextButton(onClick = { onOrderChange(streamingServices) }) {
                Text("初期順に戻す")
            }
        }

        itemsIndexed(
            items = normalizedOrder,
            key = { _, service -> service }
        ) { index, service ->
            val dragged = index == draggingIndex
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (dragged) {
                            translationY = dragOffset
                            alpha = 0.92f
                        }
                    }
                    .zIndex(if (dragged) 1f else 0f)
                    .pointerInput(normalizedOrder) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingIndex = index
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                draggingIndex = -1
                                dragOffset = 0f
                            },
                            onDragEnd = {
                                draggingIndex = -1
                                dragOffset = 0f
                                onOrderChange(normalizedOrder)
                            },
                            onDrag = { change, dragAmount ->
                                change.consumeAllChanges()
                                val currentIndex = draggingIndex
                                if (currentIndex != index && currentIndex != -1) return@detectDragGesturesAfterLongPress
                                draggingIndex = index
                                dragOffset += dragAmount.y

                                val currentInfo = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.index == index }
                                    ?: return@detectDragGesturesAfterLongPress
                                val draggedCenter = currentInfo.offset + dragOffset + currentInfo.size / 2f
                                val targetInfo = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { item ->
                                        item.index != index &&
                                            draggedCenter >= item.offset &&
                                            draggedCenter <= item.offset + item.size
                                    }
                                    ?: return@detectDragGesturesAfterLongPress

                                val targetIndex = targetInfo.index
                                val targetCenter = targetInfo.offset + targetInfo.size / 2f
                                val crossed = when {
                                    targetIndex > index -> draggedCenter > targetCenter
                                    targetIndex < index -> draggedCenter < targetCenter
                                    else -> false
                                }
                                if (crossed) {
                                    moveItem(index, targetIndex)
                                    draggingIndex = targetIndex
                                }
                            }
                        )
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("≡", style = MaterialTheme.typography.headlineMedium)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(service, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "ドラッグして順番を変更",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
    onClick: () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null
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
            trailingContent?.invoke()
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
    onCycleStatus: (Release) -> Unit,
    onTogglePin: (Release) -> Unit,
    onSelectRelease: (Release) -> Unit,
    onNoStreamingLinks: (Release) -> Unit,
    onStreamingLinkChange: (String, String) -> Unit,
    onSaveStreamingLink: (Release, String) -> Unit,
    onSearchStreamingLink: (String, Release, String) -> Unit,
    onOpenStreamingLink: (String) -> Unit,
    streamingServiceOrder: List<String>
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
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Button(
                        onClick = { onTogglePin(release) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (release.isPinned) {
                                pinnedOnButtonContainer
                            } else {
                                pinnedOffButtonContainer
                            },
                            contentColor = Color.White
                        )
                    ) {
                        Text(if (release.isPinned) "後で聞く済み" else "後で聞く")
                    }
                    Button(
                        onClick = { onCycleStatus(release) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = release.status.statusButtonContainerColor(),
                            contentColor = Color.White
                        )
                    ) {
                        Text(release.status.statusLabel())
                    }
                }
            }

            if (selected) {
                val linksByService = streamingLinks.associateBy { it.service }
                val savedLinks = streamingServiceOrder.mapNotNull { linksByService[it] }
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
                    streamingServiceOrder.forEach { service ->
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
    Later("Later"),
    Add("Add"),
    AddArtist("Add Artist"),
    StreamingOrder("Streaming Order"),
    Random("Random")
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
    AppTab.Later,
    AppTab.Random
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

private val vocalKeyOptions = listOf(
    "hiF",
    "hiF#",
    "hiG",
    "hiG#",
    "hiA",
    "hiA#",
    "hiB",
    "mid1C",
    "mid1C#",
    "mid1D",
    "mid1D#",
    "mid1E",
    "mid1F",
    "mid1F#",
    "mid1G",
    "mid1G#",
    "mid1A",
    "mid1A#",
    "mid1B",
    "mid2C",
    "mid2C#",
    "mid2D",
    "mid2D#",
    "mid2E",
    "mid2F",
    "mid2F#",
    "mid2G",
    "mid2G#"
)

private val streamingServices = listOf("Amazon Music", "YouTube Music", "Apple Music", "Spotify")
private const val STREAMING_SERVICE_ORDER_PREFS = "streaming_service_order"
private const val STREAMING_SERVICE_ORDER_KEY = "order"

private fun List<String>.normalizedStreamingServiceOrder(): List<String> {
    val knownServices = streamingServices.toSet()
    val result = mutableListOf<String>()
    for (service in this) {
        if (service in knownServices && service !in result) {
            result += service
        }
    }
    for (service in streamingServices) {
        if (service !in result) {
            result += service
        }
    }
    return result
}

private fun loadStreamingServiceOrder(context: android.content.Context): List<String> {
    val stored = context
        .getSharedPreferences(STREAMING_SERVICE_ORDER_PREFS, android.content.Context.MODE_PRIVATE)
        .getString(STREAMING_SERVICE_ORDER_KEY, null)
        ?.split("|")
        .orEmpty()
    return (stored + streamingServices).normalizedStreamingServiceOrder()
}

private fun saveStreamingServiceOrder(
    context: android.content.Context,
    order: List<String>
) {
    context.getSharedPreferences(
        STREAMING_SERVICE_ORDER_PREFS,
        android.content.Context.MODE_PRIVATE
    )
        .edit()
        .putString(STREAMING_SERVICE_ORDER_KEY, order.normalizedStreamingServiceOrder().joinToString("|"))
        .apply()
}

@Composable
private fun VocalKeyDropdown(
    value: String?,
    onValueChange: (String?) -> Unit,
    label: String,
    nullLabel: String,
    options: List<String> = vocalKeyOptions,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Button(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("$label: ${value ?: nullLabel}")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(nullLabel) },
                onClick = {
                    expanded = false
                    onValueChange(null)
                }
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        expanded = false
                        onValueChange(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun ReleaseStatusDropdown(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    options: List<String> = releaseStatusOptions
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Button(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(value.statusLabel())
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.statusLabel()) },
                    onClick = {
                        expanded = false
                        onValueChange(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun ReleaseStatusFilterDropdown(
    value: String?,
    onValueChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    options: List<String> = releaseStatusOptions
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Button(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(value?.statusLabel() ?: "全て")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("全て") },
                onClick = {
                    expanded = false
                    onValueChange(null)
                }
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.statusLabel()) },
                    onClick = {
                        expanded = false
                        onValueChange(option)
                    }
                )
            }
        }
    }
}

private val releaseStatusOptions = listOf(
    ReleaseStatus.FAVORITE,
    ReleaseStatus.BEST,
    ReleaseStatus.LIVE,
    ReleaseStatus.NONE
)

private fun String.statusLabel(): String = when (this) {
    ReleaseStatus.FAVORITE -> "お気に入り"
    ReleaseStatus.BEST -> "ベスト"
    ReleaseStatus.LIVE -> "ライブ"
    ReleaseStatus.NONE -> "未設定"
    else -> this
}

private fun String.statusButtonContainerColor(): Color = when (this) {
    ReleaseStatus.FAVORITE -> favoriteStatusButtonContainer
    ReleaseStatus.BEST -> bestStatusButtonContainer
    ReleaseStatus.LIVE -> liveStatusButtonContainer
    else -> noneStatusButtonContainer
}

private val selectedReleaseBackground = Color(0xFFEAF4FF)
private val selectedReleaseBorder = Color(0xFF6FA8DC)
private val selectedReleaseContent = Color(0xFF102A43)
private val selectedReleaseSecondaryContent = Color(0xFF486581)
private val selectedReleaseAccentContent = Color(0xFF0B5CAD)
private val selectedReleaseWarningContent = Color(0xFF9A3412)

private val noneStatusButtonContainer = Color(0xFF5B6EE1)
private val favoriteStatusButtonContainer = Color(0xFF2E7D32)
private val bestStatusButtonContainer = Color(0xFFB8860B)
private val liveStatusButtonContainer = Color(0xFFC62828)

private val pinnedOnButtonContainer = Color(0xFFE91E63)
private val pinnedOffButtonContainer = Color(0xFF9E9E9E)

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
            onUpdateArtistVocalKey = { _, _ -> },
            onRequestUnfavoriteArtist = {},
            onToggleReleaseType = {},
            onCycleReleaseStatus = {},
            onTogglePin = {},
            onSelectRelease = {},
            onNoStreamingLinks = {},
            onSetReleaseStatusFilter = {},
            onSetHomeReleaseStatusFilter = {},
            onStreamingLinkChange = { _, _ -> },
            onSaveStreamingLink = { _, _ -> },
            onRefreshSelectedArtistReleases = {},
            onClearSelectedArtist = {},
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
            streamingServiceOrder = streamingServices,
            onStreamingServiceOrderChange = {},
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
