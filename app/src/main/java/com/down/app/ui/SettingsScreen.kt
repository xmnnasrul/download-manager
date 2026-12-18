package com.down.app.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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

    var newFilter by remember { mutableStateOf("") }
    var uaDraft by remember { mutableStateOf(store.userAgent) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID")) }

    val importBookmarksLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                val count = store.importBookmarks(text)
                feedback = if (count > 0) "$count bookmark diimpor" else "File bookmark nggak kebaca"
            }
        }
    val importFiltersLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                store.importFilterUrls(text)
                feedback = "Filter list diimpor, jangan lupa update"
            }
        }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text("Setelan", style = MaterialTheme.typography.titleLarge)
            Text(
                "Atur sesuai seleramu",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsCard("Tampilan", Icons.Rounded.Palette) {
            Text("Mode tema", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        SettingsCard("Adblock", Icons.Rounded.Shield) {
            SwitchRow(
                title = "Adblock aktif",
                subtitle = "Blokir iklan dan tracker pas browsing",
                checked = adblock,
                onChange = { store.setAdblockEnabled(it) },
            )
            Text(
                "$ruleCount rule aktif • $totalBlocked iklan diblok total",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Terakhir update: ${if (lastUpdate == 0L) "belum pernah" else dateFormat.format(Date(lastUpdate))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { filters.updateNow() }, enabled = !updating) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (updating) "Lagi update..." else "Update filter sekarang")
            }
            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (whitelist.isNotEmpty()) {
                Text("Situs yang dikecualikan", style = MaterialTheme.typography.titleSmall)
                whitelist.forEach { host ->
                    CompactRow(host) { store.setWhitelisted(host, false) }
                }
            }

            Text("Sumber filter", style = MaterialTheme.typography.titleSmall)
            filterUrls.forEach { url ->
                CompactRow(url, small = true) { store.removeFilterUrl(url) }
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

        SettingsCard("Browser", Icons.Rounded.Language) {
            Text("Mesin pencari", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("google" to "Google", "duckduckgo" to "DuckDuckGo", "bing" to "Bing")
                    .forEach { (id, label) ->
                        FilterChip(
                            selected = searchEngine == id,
                            onClick = { store.setSearchEngine(id) },
                            label = { Text(label) },
                        )
                    }
            }

            SwitchRow(
                title = "Unduh cuma via Wi-Fi",
                subtitle = "Unduhan nunggu sampai koneksi Wi-Fi",
                checked = wifiOnly,
                onChange = {
                    store.setWifiOnly(it)
                    DownloadRepository.get(context).kick()
                },
            )

            Text("Batas kecepatan unduh", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

            Text("User agent", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = uaDraft,
                    onValueChange = { uaDraft = it },
                    singleLine = true,
                    placeholder = { Text("Kosongkan buat default") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    store.userAgent = uaDraft.trim()
                    feedback = "User agent disimpan"
                }) {
                    Text("Simpan")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { store.clearHistory() }) {
                    Text("Hapus riwayat (${history.size})")
                }
                OutlinedButton(onClick = { store.clearBookmarks() }) {
                    Text("Hapus bookmark (${bookmarks.size})")
                }
            }

            Text("Impor / ekspor", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        shareText(context, store.exportBookmarks(), "Ekspor bookmark")
                    },
                ) { Text("Ekspor bookmark") }
                OutlinedButton(onClick = { importBookmarksLauncher.launch(arrayOf("*/*")) }) {
                    Text("Impor bookmark")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        shareText(context, store.exportFilterUrls(), "Ekspor filter list")
                    },
                ) { Text("Ekspor filter") }
                OutlinedButton(onClick = { importFiltersLauncher.launch(arrayOf("*/*")) }) {
                    Text("Impor filter")
                }
            }
            feedback?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        SettingsCard("Tentang", Icons.Rounded.Info) {
            Text("Down 0.1.0", style = MaterialTheme.typography.titleSmall)
            Text(
                "Browser + download manager buat Android. Mesin unduhan, adblock, dan HLS ditulis di Rust; tampilannya Kotlin + Jetpack Compose.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Adblock pakai adblock-rust (Brave) dengan filter EasyList, EasyPrivacy, dan ABPindo.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Download cuma buat konten yang memang boleh kamu akses dan simpan. Nggak ada bypass DRM di app ini.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
            maxLines = 1,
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
