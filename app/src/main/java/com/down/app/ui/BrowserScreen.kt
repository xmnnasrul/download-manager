package com.down.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.ViewGroup
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.down.app.IncognitoActivity
import com.down.app.browser.BrowserViewModel
import com.down.app.data.Bookmark
import com.down.app.data.DownloadRepository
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
    // Posisi tombol media bisa digeser bebas; disimpan supaya tetap saat rotasi.
    var fabX by rememberSaveable { mutableStateOf(0f) }
    var fabY by rememberSaveable { mutableStateOf(0f) }
    var fabSize by remember { mutableStateOf(IntSize.Zero) }
    var contentSize by remember { mutableStateOf(IntSize.Zero) }
    val fabMargin = with(LocalDensity.current) { 16.dp.toPx() }
    // Notice singkat setelah media masuk antrean unduhan.
    var downloadNotice by remember { mutableStateOf<String?>(null) }
    var noticeSeq by remember { mutableStateOf(0) }
    val notifyDownload: (String) -> Unit = { title ->
        downloadNotice = title.ifBlank { "media" }
        noticeSeq++
    }
    LaunchedEffect(noticeSeq) {
        if (downloadNotice == null) return@LaunchedEffect
        delay(1800)
        downloadNotice = null
    }
    var addressFocused by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val bookmarkFlow = remember { com.down.app.data.SettingsStore.get(context) }
    val history by bookmarkFlow.history.collectAsState()
    val bookmarks by bookmarkFlow.bookmarks.collectAsState()

    LaunchedEffect(ui.activeUrl, ui.activeTabId) { urlField = TextFieldValue(ui.activeUrl) }

    // Back sekali: navigasi biasa. Back dua kali cepat: keluar aplikasi.
    var lastBackPress by remember { mutableStateOf(0L) }
    BackHandler {
        if (ui.canGoBack) {
            viewModel.goBack()
            return@BackHandler
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastBackPress < 2000L) {
            (context as? android.app.Activity)?.finish()
        } else {
            lastBackPress = now
            Toast.makeText(context, "Tekan sekali lagi untuk keluar", Toast.LENGTH_SHORT).show()
        }
    }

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
                    Icon(Icons.Rounded.Language, contentDescription = "Tab")
                }
            }
            val pillBorder by animateColorAsState(
                targetValue = if (addressFocused) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
                label = "address-bar-border",
            )
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.5.dp, pillBorder),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    Modifier.padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (ui.incognito) {
                        Icon(
                            Icons.Rounded.VisibilityOff,
                            contentDescription = "Incognito",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp),
                    ) {
                        BasicTextField(
                            value = urlField,
                            onValueChange = { urlField = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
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
                                .fillMaxWidth()
                                .onFocusChanged { focus ->
                                    addressFocused = focus.isFocused
                                    if (focus.isFocused) {
                                        urlField = urlField.copy(
                                            selection = TextRange(0, urlField.text.length),
                                        )
                                    }
                                },
                        )
                        if (urlField.text.isEmpty()) {
                            Text(
                                "Cari atau tempel link...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                            )
                        }
                    }
                    if (urlField.text.isNotEmpty()) {
                        IconButton(
                            onClick = { urlField = TextFieldValue("") },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Hapus isi address bar",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            IconButton(onClick = { if (ui.loading) viewModel.stopLoading() else viewModel.reload() }) {
                Icon(
                    if (ui.loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = if (ui.loading) "Stop" else "Reload",
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Menu")
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Tab baru") },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        onClick = { showMenu = false; viewModel.newTab(false) },
                    )
                    DropdownMenuItem(
                        text = { Text("Tab incognito") },
                        leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null) },
                        onClick = { showMenu = false; openIncognito(context, viewModel) },
                    )
                    DropdownMenuItem(
                        text = { Text("Riwayat") },
                        leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null) },
                        onClick = { showMenu = false; showHistory = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Bookmark") },
                        leadingIcon = { Icon(Icons.Rounded.Star, contentDescription = null) },
                        onClick = { showMenu = false; showBookmarks = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Cari di halaman") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        onClick = { showMenu = false; findQuery = ""; viewModel.showFind() },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (ui.desktopMode) "Mode HP di situs ini"
                                else "Mode desktop di situs ini"
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.DesktopWindows, contentDescription = null) },
                        onClick = { showMenu = false; viewModel.toggleDesktopForActiveSite() },
                    )
                    DropdownMenuItem(
                        text = { Text("Unduh dari clipboard") },
                        leadingIcon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            val clipboard =
                                context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val text = clipboard?.primaryClip
                                ?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.text?.toString()
                            if (text.isNullOrBlank()) {
                                Toast.makeText(context, "Clipboard kosong", Toast.LENGTH_SHORT).show()
                            } else {
                                viewModel.handleClipboardUrl(text)
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("${ui.blocked} iklan diblok di halaman ini") },
                        enabled = false,
                        onClick = {},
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
                    if (viewModel.isolatedIncognito) {
                        DropdownMenuItem(
                            text = { Text("Bersihkan data incognito") },
                            onClick = { showMenu = false; viewModel.clearIncognitoData() },
                        )
                    }
                }
            }
        }

        if (ui.loading) {
            LinearProgressIndicator(
                progress = { ui.progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }

        if (ui.findVisible) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = {
                        findQuery = it
                        viewModel.findInPage(it)
                    },
                    singleLine = true,
                    placeholder = { Text("Cari di halaman") },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    ui.findResult,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                IconButton(onClick = { viewModel.findNext(false) }) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Sebelumnya")
                }
                IconButton(onClick = { viewModel.findNext(true) }) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Berikutnya")
                }
                IconButton(onClick = { viewModel.hideFind() }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup pencarian")
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { contentSize = it },
        ) {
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
            fun clampX(value: Float): Float =
                value.coerceIn(-(contentSize.width - fabSize.width - fabMargin).coerceAtLeast(0f), 0f)

            fun clampY(value: Float): Float =
                value.coerceIn(-(contentSize.height - fabSize.height - fabMargin).coerceAtLeast(0f), 0f)

            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .offset { IntOffset(clampX(fabX).roundToInt(), clampY(fabY).roundToInt()) }
                    .pointerInput(contentSize, fabSize) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            fabX = clampX(fabX + dragAmount.x)
                            fabY = clampY(fabY + dragAmount.y)
                        }
                    },
            ) {
                MediaFab(
                    count = ui.media.size,
                    onClick = { showMedia = true },
                    modifier = Modifier.onSizeChanged { fabSize = it },
                )
            }
            DownloadNotice(
                notice = downloadNotice,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 96.dp, bottom = 20.dp),
            )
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
                        "Tab terbuka",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${ui.tabs.size} tab",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (ui.tabs.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = {
                            showTabs = false
                            viewModel.closeAllTabs()
                        }) {
                            Text("Tutup semua")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { showTabs = false; viewModel.newTab(false) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tab baru")
                    }
                    FilledTonalButton(
                        onClick = { showTabs = false; openIncognito(context, viewModel) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Incognito")
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(ui.tabs, key = { it.id }) { tab ->
                        val active = tab.id == ui.activeTabId
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectTab(tab.id)
                                    showTabs = false
                                },
                        ) {
                            Row(
                                Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (tab.incognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Language,
                                    contentDescription = if (tab.incognito) "Incognito" else null,
                                    tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        tab.title.ifBlank { "Tab baru" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    )
                                    Text(
                                        tab.url,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { viewModel.closeTab(tab.id) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Tutup tab")
                                }
                            }
                        }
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
            previewSource = viewModel::previewSource,
            onDownload = { item ->
                val queued = viewModel.downloadMedia(item)
                showMedia = false
                if (queued) notifyDownload(item.title)
            },
            onDownloadAudio = { item ->
                viewModel.downloadAudioOnly(item)
                showMedia = false
                notifyDownload("${item.title} (audio)")
            },
            onDownloadAll = { list ->
                viewModel.downloadAll(list)
                showMedia = false
                if (list.isNotEmpty()) notifyDownload("${list.size} media")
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
                val queued = viewModel.downloadMedia(it)
                previewItem = null
                if (queued) notifyDownload(it.title)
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

    ui.qualityPrompt?.let { prompt ->
        ModalBottomSheet(onDismissRequest = { viewModel.dismissQuality() }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text("Pilih kualitas", style = MaterialTheme.typography.titleMedium)
                Text(
                    prompt.item.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                prompt.options.forEach { option ->
                    ListItem(
                        headlineContent = { Text(option.label) },
                        leadingContent = {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                        },
                        modifier = Modifier.clickable { viewModel.chooseQuality(option) },
                    )
                }
            }
        }
    }

    ui.duplicatePrompt?.let { prompt ->
        val host = remember(prompt.item.url) {
            runCatching { Uri.parse(prompt.item.url).host }.getOrNull()
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissDuplicate() },
            icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
            title = { Text("Media ini sudah ada") },
            text = {
                Column {
                    Text(
                        prompt.item.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!host.isNullOrBlank()) {
                        Text(
                            host,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${prompt.reason} Tetap unduh lagi?",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmDuplicate() }) {
                    Text("Tetap unduh")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissDuplicate() }) {
                    Text("Batal")
                }
            },
        )
    }

    ui.longPress?.let { info ->
        ModalBottomSheet(onDismissRequest = { viewModel.dismissLongPress() }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    info.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                ListItem(
                    headlineContent = { Text("Buka di tab baru") },
                    leadingContent = {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                    },
                    modifier = Modifier.clickable { viewModel.openLongPressInNewTab() },
                )
                if (info.downloadable) {
                    ListItem(
                        headlineContent = {
                            Text(if (info.isImage) "Unduh gambar" else "Unduh tautan")
                        },
                        leadingContent = {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                        },
                        modifier = Modifier.clickable { viewModel.downloadLongPress() },
                    )
                }
                ListItem(
                    headlineContent = { Text("Salin tautan") },
                    leadingContent = {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                    },
                    modifier = Modifier.clickable {
                        val clipboard =
                            context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("link", info.url))
                        viewModel.dismissLongPress()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaFab(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = count > 0,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = 0.85f),
        exit = fadeOut() + scaleOut(targetScale = 0.85f),
    ) {
        ExtendedFloatingActionButton(
            onClick = onClick,
            icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
            text = { Text("$count media") },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun DownloadNotice(notice: String?, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = notice != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.inverseSurface,
            tonalElevation = 6.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        "Masuk antrean unduhan",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                    )
                    Text(
                        notice.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaSheet(
    media: List<MediaItem>,
    filter: MediaKind?,
    onFilter: (MediaKind?) -> Unit,
    previewSource: (MediaItem) -> String,
    onDownload: (MediaItem) -> Unit,
    onDownloadAudio: (MediaItem) -> Unit,
    onDownloadAll: (List<MediaItem>) -> Unit,
    onPreview: (MediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val thumbCache = remember { LruCache<String, Bitmap>(60) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            var onlyPlayed by remember { mutableStateOf(true) }
            val filtered = (if (filter == null) media else media.filter { it.kind == filter })
                .filter { !onlyPlayed || it.played || it.isBlob }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Media di halaman ini",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${filtered.size} siap dipilih • ${media.size} ketemu • ketuk buat preview",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = { onDownloadAll(filtered) }, enabled = filtered.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Unduh semua")
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = onlyPlayed, onClick = { onlyPlayed = !onlyPlayed }, label = { Text("Sudah diputar") })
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
                EmptyHint(
                    icon = Icons.Rounded.Language,
                    title = "Belum ada media yang ketemu",
                    subtitle = "Coba putar videonya dulu, nanti muncul di sini.",
                )
            } else {
                LazyColumn(
                    Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filtered, key = { it.url }) { item ->
                        MediaRow(item, thumbCache, previewSource, onDownload, onDownloadAudio, onPreview)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaThumbnail(
    item: MediaItem,
    previewSource: String,
    cache: LruCache<String, Bitmap>,
) {
    val bitmap by produceState<Bitmap?>(initialValue = cache.get(item.url), item.url, previewSource) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val headers = HashMap<String, String>()
                    headers["User-Agent"] = DownloadRepository.USER_AGENT
                    CookieManager.getInstance().getCookie(item.url)?.let { headers["Cookie"] = it }
                    if (item.pageUrl.startsWith("http")) headers["Referer"] = item.pageUrl
                    val retriever = MediaMetadataRetriever()
                    try {
                        when {
                            previewSource.startsWith("file://") ->
                                retriever.setDataSource(previewSource.removePrefix("file://"))
                            previewSource.startsWith("http") ->
                                retriever.setDataSource(previewSource, headers)
                            else -> return@runCatching null
                        }
                        retriever.getFrameAtTime(0)
                    } finally {
                        runCatching { retriever.release() }
                    }
                }.getOrNull()?.also { cache.put(item.url, it) }
            }
        }
    }
    val frame = bitmap
    if (frame != null) {
        Image(
            bitmap = frame.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Icon(
            if (item.kind == MediaKind.AUDIO) Icons.Rounded.MusicNote else Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun MediaRow(
    item: MediaItem,
    thumbCache: LruCache<String, Bitmap>,
    previewSource: (MediaItem) -> String,
    onDownload: (MediaItem) -> Unit,
    onDownloadAudio: (MediaItem) -> Unit,
    onPreview: (MediaItem) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable { onPreview(item) }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (item.kind == MediaKind.IMAGE) {
                AsyncImage(
                    model = item.url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                MediaThumbnail(item, previewSource(item), thumbCache)
                Icon(
                    if (item.kind == MediaKind.AUDIO) Icons.Rounded.MusicNote
                    else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp)
                        .size(18.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                        .padding(2.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            val label = mediaKindLabel(item)
            val host = remember(item.url) { runCatching { Uri.parse(item.url).host }.getOrNull() }
            Text(
                buildString {
                    append(label)
                    if (!host.isNullOrBlank()) { append(" • "); append(host) }
                    item.size?.let { append(" • "); append(formatSize(it)) }
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (item.kind == MediaKind.VIDEO || item.kind == MediaKind.STREAM ||
            item.kind == MediaKind.BLOB
        ) {
            IconButton(onClick = { onDownloadAudio(item) }) {
                Icon(Icons.Rounded.MusicNote, contentDescription = "Unduh audio aja")
            }
        }
        FilledTonalIconButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onDownload(item)
        }) {
            Icon(Icons.Rounded.Download, contentDescription = "Unduh")
        }
    }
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
                EmptyHint(
                    icon = Icons.Rounded.History,
                    title = "Belum ada riwayat",
                    subtitle = "Situs yang kamu buka bakal muncul di sini.",
                )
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
                                Icon(Icons.Rounded.History, contentDescription = null)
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
                EmptyHint(
                    icon = Icons.Rounded.Star,
                    title = "Belum ada bookmark",
                    subtitle = "Simpen situs favoritmu biar gampang dibuka lagi.",
                )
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
                            leadingContent = { Icon(Icons.Rounded.Star, contentDescription = null) },
                            trailingContent = {
                                IconButton(onClick = { onRemove(bookmark.url) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Hapus bookmark")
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
private fun EmptyHint(icon: ImageVector, title: String, subtitle: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun mediaKindLabel(item: MediaItem): String = when (item.kind) {
    MediaKind.VIDEO -> "Video"
    MediaKind.STREAM -> if (item.url.contains(".mpd", true)) "Streaming (DASH)" else "Streaming (HLS)"
    MediaKind.AUDIO -> "Audio"
    MediaKind.IMAGE -> "Gambar"
    MediaKind.BLOB -> "Stream (blob)"
}

private fun mediaKindIcon(item: MediaItem): ImageVector = when (item.kind) {
    MediaKind.AUDIO -> Icons.Rounded.MusicNote
    MediaKind.IMAGE -> Icons.Rounded.Image
    else -> Icons.Rounded.PlayArrow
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
            Column(
                Modifier
                    .fillMaxSize()
                    // Dialog di Android 15+ menggambar sampai bawah navigation bar;
                    // safeDrawing jaga konten (termasuk tombol unduh) tetap kelihatan.
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            mediaKindIcon(item),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            buildString {
                                append(mediaKindLabel(item))
                                item.size?.let { append(" • "); append(formatSize(it)) }
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                    }
                }
                // Aksi unduh ditaruh di atas player supaya nggak kepotong navigation bar.
                Surface(tonalElevation = 3.dp) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 12.dp),
                    ) {
                        val host = remember(item.url) {
                            runCatching { Uri.parse(item.url).host }.getOrNull()
                        }
                        if (!host.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Language,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    host,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        Button(
                            onClick = { onDownload(item) },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 14.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Unduh sekarang")
                        }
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
                        item.kind == MediaKind.AUDIO ||
                        (item.kind == MediaKind.BLOB && previewUrl.startsWith("file://"))
                    when {
                        item.kind == MediaKind.IMAGE -> AsyncImage(
                            model = item.url,
                            contentDescription = item.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        playable -> VideoPreview(previewUrl, item.pageUrl)
                        else -> Column(
                            Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.4f),
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                if (item.isBlob) {
                                    "Stream masih direkam. Tunggu sampai selesai, lalu preview atau unduh."
                                } else {
                                    "Preview cuma buat video dan gambar. Stream blob bisa langsung diunduh."
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openIncognito(context: Context, viewModel: BrowserViewModel) {
    if (viewModel.isolatedIncognito) {
        viewModel.newTab(true)
    } else {
        context.startActivity(Intent(context, IncognitoActivity::class.java))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(url: String, referer: String) {
    val context = LocalContext.current
    var error by remember(url) { mutableStateOf<String?>(null) }
    var attempt by remember(url) { mutableStateOf(0) }
    val exoPlayer = remember(url, referer, attempt) {
        // Samain header dengan jalur download: banyak host nolak tanpa Referer/UA.
        // Cookie sesi WebView juga ikut, karena host sering mengikat URL media ke sesi halaman.
        val cookie = CookieManager.getInstance().getCookie(url)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(DownloadRepository.USER_AGENT)
            .setDefaultRequestProperties(
                buildMap {
                    if (referer.startsWith("http")) put("Referer", referer)
                    if (!cookie.isNullOrBlank()) put("Cookie", cookie)
                },
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build().apply {
                if (url.contains(".m3u8", ignoreCase = true)) {
                    setMediaSource(
                        HlsMediaSource.Factory(httpFactory)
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
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    keepScreenOn = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setControllerShowTimeoutMs(2500)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        error?.let { code ->
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "Preview nggak bisa diputar",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Error: $code. Media bisa jadi butuh sesi halaman atau cuma potongan stream. Coba lagi, atau langsung unduh aja.",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { error = null; attempt++ }) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Coba lagi")
                }
            }
        }
    }
}
