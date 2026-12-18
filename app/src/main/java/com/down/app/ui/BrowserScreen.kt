package com.down.app.ui

import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.down.app.browser.BrowserViewModel
import com.down.app.data.Bookmark
import com.down.app.data.HistoryEntry
import com.down.app.data.MediaItem
import com.down.app.data.MediaKind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(viewModel: BrowserViewModel) {
    val ui by viewModel.ui.collectAsState()
    var urlField by remember { mutableStateOf(TextFieldValue("")) }
    var showTabs by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showMedia by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var mediaFilter by remember { mutableStateOf<MediaKind?>(null) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val bookmarkFlow = remember { com.down.app.data.SettingsStore.get(context) }
    val history by bookmarkFlow.history.collectAsState()
    val bookmarks by bookmarkFlow.bookmarks.collectAsState()

    LaunchedEffect(ui.activeUrl, ui.activeTabId) { urlField = TextFieldValue(ui.activeUrl) }

    BackHandler(enabled = ui.canGoBack) { viewModel.goBack() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { showTabs = true }) {
                BadgedBox(badge = {
                    if (ui.tabs.size > 1) Badge { Text("${ui.tabs.size}") }
                }) {
                    Icon(Icons.Default.Language, contentDescription = "Tab")
                }
            }
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (ui.incognito) {
                        Icon(
                            Icons.Default.VisibilityOff,
                            contentDescription = "Incognito",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    BasicTextField(
                        value = urlField,
                        onValueChange = { urlField = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = {
                            viewModel.loadUrl(urlField.text)
                            focusManager.clearFocus()
                        }),
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp)
                            .onFocusChanged { focus ->
                                if (focus.isFocused) {
                                    urlField = urlField.copy(
                                        selection = TextRange(0, urlField.text.length),
                                    )
                                }
                            },
                    )
                    if (urlField.text.isNotEmpty()) {
                        IconButton(
                            onClick = { urlField = TextFieldValue("") },
                            modifier = Modifier.width(36.dp),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Hapus isi address bar")
                        }
                    }
                }
            }
            IconButton(onClick = { viewModel.loadUrl(urlField.text) }) {
                Icon(Icons.Default.Search, contentDescription = "Buka")
            }
            IconButton(onClick = { if (ui.loading) viewModel.stopLoading() else viewModel.reload() }) {
                Icon(
                    if (ui.loading) Icons.Default.Close else Icons.Default.Refresh,
                    contentDescription = "Reload",
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Tab baru") },
                        onClick = { showMenu = false; viewModel.newTab(false) },
                    )
                    DropdownMenuItem(
                        text = { Text("Tab incognito") },
                        onClick = { showMenu = false; viewModel.newTab(true) },
                    )
                    DropdownMenuItem(
                        text = { Text("Riwayat") },
                        onClick = { showMenu = false; showHistory = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Bookmark") },
                        onClick = { showMenu = false; showBookmarks = true },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (ui.whitelisted) "Aktifkan adblock di situs ini"
                                else "Matikan adblock di situs ini"
                            )
                        },
                        onClick = { showMenu = false; viewModel.toggleAdblockForActiveSite() },
                    )
                    DropdownMenuItem(
                        text = { Text("Bersihkan data incognito") },
                        onClick = { showMenu = false; viewModel.clearIncognitoData() },
                    )
                }
            }
        }

        if (ui.loading) {
            LinearProgressIndicator(
                progress = { ui.progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (ui.activeTabId != 0L) {
                key(ui.activeTabId) {
                    AndroidView(
                        factory = { ctx ->
                            val existing = viewModel.webViewFor(ui.activeTabId) ?: WebView(ctx)
                            (existing.parent as? ViewGroup)?.removeView(existing)
                            existing
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (ui.media.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { showMedia = true },
                    icon = { Icon(Icons.Default.Download, contentDescription = null) },
                    text = { Text("${ui.media.size} media") },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                )
            }
        }
    }

    if (showTabs) {
        ModalBottomSheet(onDismissRequest = { showTabs = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Tab",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showTabs = false; viewModel.newTab(false) }) {
                        Text("Tab baru")
                    }
                    TextButton(onClick = { showTabs = false; viewModel.newTab(true) }) {
                        Text("Incognito")
                    }
                }
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(ui.tabs, key = { it.id }) { tab ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    tab.title.ifBlank { "Tab baru" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(tab.url, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                if (tab.incognito) {
                                    Icon(Icons.Default.VisibilityOff, contentDescription = "Incognito")
                                } else {
                                    Icon(Icons.Default.Language, contentDescription = null)
                                }
                            },
                            trailingContent = {
                                IconButton(onClick = { viewModel.closeTab(tab.id) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Tutup tab")
                                }
                            },
                            modifier = Modifier.clickable {
                                viewModel.selectTab(tab.id)
                                showTabs = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (showMedia) {
        MediaSheet(
            media = ui.media,
            filter = mediaFilter,
            onFilter = { mediaFilter = it },
            onDownload = { item ->
                viewModel.downloadMedia(item)
                showMedia = false
            },
            onDownloadAll = { list ->
                list.forEach { viewModel.downloadMedia(it) }
                showMedia = false
            },
            onPreview = { item ->
                showMedia = false
                previewItem = item
            },
            onDismiss = { showMedia = false },
        )
    }

    previewItem?.let { item ->
        MediaPreviewDialog(
            item = item,
            previewUrl = viewModel.previewSource(item),
            onDismiss = { previewItem = null },
            onDownload = {
                viewModel.downloadMedia(it)
                previewItem = null
            },
        )
    }

    if (showHistory) {
        HistorySheet(
            entries = history,
            onOpen = { url -> viewModel.loadUrl(url); showHistory = false },
            onClear = { bookmarkFlow.clearHistory() },
            onDismiss = { showHistory = false },
        )
    }

    if (showBookmarks) {
        BookmarksSheet(
            bookmarks = bookmarks,
            onOpen = { url -> viewModel.loadUrl(url); showBookmarks = false },
            onRemove = { url -> bookmarkFlow.removeBookmark(url) },
            onDismiss = { showBookmarks = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaSheet(
    media: List<MediaItem>,
    filter: MediaKind?,
    onFilter: (MediaKind?) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onDownloadAll: (List<MediaItem>) -> Unit,
    onPreview: (MediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            val filtered = if (filter == null) media else media.filter { it.kind == filter }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Media di halaman ini",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onDownloadAll(filtered) }, enabled = filtered.isNotEmpty()) {
                    Text("Unduh semua")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text("Semua") })
                val options = listOf(
                    MediaKind.VIDEO to "Video",
                    MediaKind.STREAM to "Streaming",
                    MediaKind.AUDIO to "Audio",
                    MediaKind.IMAGE to "Gambar",
                    MediaKind.BLOB to "Stream",
                )
                options.forEach { (kind, label) ->
                    FilterChip(
                        selected = filter == kind,
                        onClick = { onFilter(kind) },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                Text(
                    "Belum ada media yang ketemu. Coba putar videonya dulu, nanti muncul di sini.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(filtered, key = { it.url }) { item ->
                        MediaRow(item, onDownload, onPreview)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(
    item: MediaItem,
    onDownload: (MediaItem) -> Unit,
    onPreview: (MediaItem) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onPreview(item) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.kind == MediaKind.IMAGE) {
            AsyncImage(
                model = item.url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        } else {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            val label = when (item.kind) {
                MediaKind.VIDEO -> "Video"
                MediaKind.STREAM -> "Streaming (HLS)"
                MediaKind.AUDIO -> "Audio"
                MediaKind.IMAGE -> "Gambar"
                MediaKind.BLOB -> "Stream (blob)"
            }
            Text(
                buildString {
                    append(label)
                    item.size?.let { append(" • "); append(formatSize(it)) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onDownload(item) }) {
            Icon(Icons.Default.Download, contentDescription = "Unduh")
        }
    }
    HorizontalDivider()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    entries: List<HistoryEntry>,
    onOpen: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Riwayat",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClear) { Text("Hapus semua") }
            }
            if (entries.isEmpty()) {
                Text("Belum ada riwayat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(entries, key = { it.url + it.timestamp }) { entry ->
                        ListItem(
                            headlineContent = {
                                Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(entry.url, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                Icon(Icons.Default.History, contentDescription = null)
                            },
                            modifier = Modifier.clickable { onOpen(entry.url) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksSheet(
    bookmarks: List<Bookmark>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("Bookmark", style = MaterialTheme.typography.titleMedium)
            if (bookmarks.isEmpty()) {
                Text("Belum ada bookmark.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(bookmarks, key = { it.url }) { bookmark ->
                        ListItem(
                            headlineContent = {
                                Text(bookmark.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(bookmark.url, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = { Icon(Icons.Default.Star, contentDescription = null) },
                            trailingContent = {
                                IconButton(onClick = { onRemove(bookmark.url) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Hapus bookmark")
                                }
                            },
                            modifier = Modifier.clickable { onOpen(bookmark.url) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaPreviewDialog(
    item: MediaItem,
    previewUrl: String,
    onDismiss: () -> Unit,
    onDownload: (MediaItem) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.title,
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup")
                    }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    val playable = item.kind == MediaKind.VIDEO || item.kind == MediaKind.STREAM ||
                        (item.kind == MediaKind.BLOB && previewUrl.startsWith("file://"))
                    when {
                        item.kind == MediaKind.IMAGE -> AsyncImage(
                            model = item.url,
                            contentDescription = item.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        playable -> VideoPreview(previewUrl)
                        else -> Text(
                            "Preview cuma buat video dan gambar. Stream blob bisa langsung diunduh.",
                            color = Color.White,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                Button(
                    onClick = { onDownload(item) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Text("Unduh")
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(url: String) {
    val context = LocalContext.current
    val exoPlayer = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            if (url.contains(".m3u8", ignoreCase = true)) {
                setMediaSource(
                    HlsMediaSource.Factory(DefaultHttpDataSource.Factory())
                        .createMediaSource(Media3Item.fromUri(url)),
                )
            } else {
                setMediaItem(Media3Item.fromUri(url))
            }
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
