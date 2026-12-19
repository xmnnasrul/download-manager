package com.down.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.down.app.core.RustCore
import com.down.app.data.DownloadRepository
import com.down.app.data.FilterListManager
import com.down.app.data.SettingsStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val store = remember { SettingsStore.get(context) }
    val filters = remember { FilterListManager.get(context) }

    val adblock by store.adblockEnabled.collectAsState()
    val whitelist by store.whitelist.collectAsState()
    val filterUrls by store.filterUrls.collectAsState()
    val ruleCount by store.ruleCount.collectAsState()
    val lastUpdate by store.lastFilterUpdate.collectAsState()
    val totalBlocked by store.totalBlocked.collectAsState()
    val history by store.history.collectAsState()
    val bookmarks by store.bookmarks.collectAsState()
    val updating by filters.updating.collectAsState()
    val status by filters.status.collectAsState()
    val searchEngine by store.searchEngine.collectAsState()
    val wifiOnly by store.wifiOnly.collectAsState()
    val themeMode by store.themeMode.collectAsState()
    val speedLimit by store.speedLimit.collectAsState()
    val saveFolder by store.saveFolder.collectAsState()
    val downloadedUrls by store.downloadedUrls.collectAsState()

    var newFilter by remember { mutableStateOf("") }
    var uaDraft by remember { mutableStateOf(store.userAgent) }
    var uaFeedback by remember { mutableStateOf<String?>(null) }
    var dataFeedback by remember { mutableStateOf<String?>(null) }
    var pendingClear by remember { mutableStateOf<ClearTarget?>(null) }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID")) }

    val importBookmarksLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                val count = store.importBookmarks(text)
                dataFeedback = if (count > 0) "$count bookmark diimpor" else "File bookmark nggak kebaca"
            }
        }
    val importFiltersLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                store.importFilterUrls(text)
                dataFeedback = "Filter list diimpor, jangan lupa update"
            }
        }
    val folderLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                store.setSaveFolder(uri.toString())
            }
        }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            Text("Setelan", style = MaterialTheme.typography.titleLarge)
            Text(
                "Atur sesuai seleramu",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsCard("Tampilan", Icons.Rounded.Palette) {
            GroupLabel("Mode tema")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "system" to ("Sistem" to Icons.Rounded.BrightnessAuto),
                    "light" to ("Terang" to Icons.Rounded.LightMode),
                    "dark" to ("Gelap" to Icons.Rounded.DarkMode),
                ).forEach { (id, pair) ->
                    val (label, icon) = pair
                    FilterChip(
                        selected = themeMode == id,
                        onClick = { store.setThemeMode(id) },
                        label = { Text(label) },
                        leadingIcon = { Icon(icon, contentDescription = null, Modifier.size(16.dp)) },
                    )
                }
            }
        }

        SettingsCard("Browser", Icons.Rounded.Language) {
            GroupLabel("Mesin pencari")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("google" to "Google", "duckduckgo" to "DuckDuckGo", "bing" to "Bing")
                    .forEach { (id, label) ->
                        FilterChip(
                            selected = searchEngine == id,
                            onClick = { store.setSearchEngine(id) },
                            label = { Text(label) },
                        )
                    }
            }

            GroupLabel("User agent")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = uaDraft,
                    onValueChange = { uaDraft = it },
                    singleLine = true,
                    placeholder = { Text("Default") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        store.userAgent = uaDraft.trim()
                        uaFeedback = "User agent disimpan"
                    },
                    enabled = uaDraft.trim() != store.userAgent,
                ) {
                    Text("Simpan")
                }
            }
            SupportingText("Kosongkan buat pakai user agent bawaan sistem.")
            uaFeedback?.let { FeedbackText(it) }
        }

        SettingsCard("Unduhan", Icons.Rounded.Speed) {
            SwitchRow(
                title = "Unduh cuma via Wi-Fi",
                subtitle = "Unduhan nunggu sampai koneksi Wi-Fi",
                checked = wifiOnly,
                onChange = {
                    store.setWifiOnly(it)
                    DownloadRepository.get(context).kick()
                },
            )

            GroupLabel("Batas kecepatan unduh")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    0L to "Tanpa batas",
                    1L to "1 MB/s",
                    2L to "2 MB/s",
                    5L to "5 MB/s",
                ).forEach { (mbps, label) ->
                    val bytes = mbps * 1024 * 1024
                    FilterChip(
                        selected = speedLimit == bytes,
                        onClick = {
                            store.setSpeedLimit(bytes)
                            RustCore.nativeSetSpeedLimit(bytes)
                        },
                        label = { Text(label) },
                    )
                }
            }

            GroupLabel("Folder simpan")
            SupportingText(
                if (saveFolder.isBlank()) {
                    "Default: Download/Down. File unduhan yang selesai disimpan ke sini."
                } else {
                    "File unduhan disimpan ke: ${folderLabel(saveFolder)}"
                },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { folderLauncher.launch(null) }) {
                    Icon(Icons.Rounded.Folder, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (saveFolder.isBlank()) "Pilih folder" else "Ganti folder")
                }
                if (saveFolder.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.contentResolver.releasePersistableUriPermission(
                                    Uri.parse(saveFolder),
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                )
                            }
                            store.setSaveFolder(null)
                        },
                    ) {
                        Text("Pakai default")
                    }
                }
            }
        }

        SettingsCard("Adblock", Icons.Rounded.Shield) {
            SwitchRow(
                title = "Adblock aktif",
                subtitle = "Blokir iklan dan tracker pas browsing",
                checked = adblock,
                onChange = { store.setAdblockEnabled(it) },
            )
            SupportingText("$ruleCount rule aktif · $totalBlocked iklan diblok total")
            SupportingText(
                "Terakhir update: ${if (lastUpdate == 0L) "belum pernah" else dateFormat.format(Date(lastUpdate))}",
            )
            OutlinedButton(onClick = { filters.updateNow() }, enabled = !updating) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (updating) "Lagi update..." else "Update filter sekarang")
            }
            status?.let { SupportingText(it) }

            GroupLabel("Situs yang dikecualikan")
            if (whitelist.isEmpty()) {
                SupportingText("Belum ada situs yang dikecualikan.")
            } else {
                whitelist.forEach { host ->
                    CompactRow(host) { store.setWhitelisted(host, false) }
                }
            }

            GroupLabel("Sumber filter")
            if (filterUrls.isEmpty()) {
                SupportingText("Belum ada sumber filter.")
            } else {
                filterUrls.forEach { url ->
                    CompactRow(url, small = true) { store.removeFilterUrl(url) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newFilter,
                    onValueChange = { newFilter = it },
                    singleLine = true,
                    label = { Text("URL filter list") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        store.addFilterUrl(newFilter)
                        newFilter = ""
                    },
                    enabled = newFilter.isNotBlank(),
                ) {
                    Text("Tambah")
                }
            }
        }

        SettingsCard("Data", Icons.Rounded.Storage) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { pendingClear = ClearTarget.History },
                    enabled = history.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Riwayat (${history.size})")
                }
                OutlinedButton(
                    onClick = { pendingClear = ClearTarget.Bookmarks },
                    enabled = bookmarks.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Bookmark (${bookmarks.size})")
                }
                OutlinedButton(
                    onClick = { pendingClear = ClearTarget.DownloadedUrls },
                    enabled = downloadedUrls.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("URL terunduh (${downloadedUrls.size})")
                }
            }
            SupportingText(
                "URL terunduh dipakai buat ngingetin kalau media yang sama mau diunduh dobel. " +
                    "Hapus kalau URL lama nggak perlu dianggap duplikat lagi.",
            )

            GroupLabel("Impor / ekspor")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        shareText(context, store.exportBookmarks(), "Ekspor bookmark")
                    },
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ekspor bookmark")
                }
                OutlinedButton(onClick = { importBookmarksLauncher.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor bookmark")
                }
                OutlinedButton(
                    onClick = {
                        shareText(context, store.exportFilterUrls(), "Ekspor filter list")
                    },
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ekspor filter")
                }
                OutlinedButton(onClick = { importFiltersLauncher.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor filter")
                }
            }
            SupportingText("Ekspor mengirim file teks lewat menu bagikan.")
            dataFeedback?.let { FeedbackText(it) }
        }

        SettingsCard("Tentang", Icons.Rounded.Info) {
            Text(
                "Down ${versionName.ifBlank { "0.1.0" }}",
                style = MaterialTheme.typography.titleSmall,
            )
            SupportingText(
                "Browser + download manager buat Android. Mesin unduhan, adblock, dan HLS ditulis di Rust; tampilannya Kotlin + Jetpack Compose.",
            )
            SupportingText(
                "Adblock pakai adblock-rust (Brave) dengan filter EasyList, EasyPrivacy, dan ABPindo.",
            )
            SupportingText(
                "Download cuma buat konten yang memang boleh kamu akses dan simpan. Nggak ada bypass DRM di app ini.",
            )
        }

        Spacer(Modifier.height(4.dp))
    }

    pendingClear?.let { target ->
        val message = when (target) {
            ClearTarget.History -> "Semua riwayat browsing bakal dihapus."
            ClearTarget.Bookmarks ->
                "${bookmarks.size} bookmark bakal hilang. Ekspor dulu kalau masih butuh."
            ClearTarget.DownloadedUrls ->
                "URL yang diingat buat deteksi duplikat dikosongkan. Unduhan lama tetap ada."
        }
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = {
                Text(
                    when (target) {
                        ClearTarget.History -> "Hapus semua riwayat?"
                        ClearTarget.Bookmarks -> "Hapus semua bookmark?"
                        ClearTarget.DownloadedUrls -> "Hapus URL terunduh?"
                    },
                )
            },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        when (target) {
                            ClearTarget.History -> store.clearHistory()
                            ClearTarget.Bookmarks -> store.clearBookmarks()
                            ClearTarget.DownloadedUrls -> store.clearDownloadedUrls()
                        }
                        pendingClear = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = null }) { Text("Batal") }
            },
        )
    }
}

/** Aksi hapus di kartu Data yang butuh konfirmasi. */
private enum class ClearTarget { History, Bookmarks, DownloadedUrls }

/** Nama folder yang enak dibaca dari tree URI SAF, mis. "Download/Down". */
private fun folderLabel(treeUri: String): String = runCatching {
    val decoded = Uri.decode(treeUri)
    val docId = decoded.substringAfter("/tree/").substringBefore('#')
    docId.substringAfter(':').ifBlank { docId }
}.getOrDefault(treeUri)

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 4.dp),
            ) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

/** Label grup di dalam kartu - lebih kecil dari judul kartu, lebih tegas dari isi. */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SupportingText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun FeedbackText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            SupportingText(subtitle)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CompactRow(text: String, small: Boolean = false, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            Modifier.weight(1f),
            style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            maxLines = if (small) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, contentDescription = "Hapus")
        }
    }
}

private fun shareText(context: Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, title)) }
}
