package com.down.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.content.Intent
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
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Setelan", style = MaterialTheme.typography.titleLarge)

        SectionTitle("Adblock")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Adblock aktif")
                Text(
                    "Blokir iklan dan tracker pas browsing",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = adblock, onCheckedChange = { store.setAdblockEnabled(it) })
        }
        Text(
            "$ruleCount rule aktif • $totalBlocked iklan diblok total",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Terakhir update: ${if (lastUpdate == 0L) "belum pernah" else dateFormat.format(Date(lastUpdate))}",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = { filters.updateNow() }, enabled = !updating) {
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        host,
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { store.setWhitelisted(host, false) }) {
                        Icon(Icons.Default.Close, contentDescription = "Hapus")
                    }
                }
            }
        }

        Text("Sumber filter", style = MaterialTheme.typography.titleSmall)
        filterUrls.forEach { url ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    url,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { store.removeFilterUrl(url) }) {
                    Icon(Icons.Default.Close, contentDescription = "Hapus")
                }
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

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("Browser")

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

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Unduh cuma via Wi-Fi")
                Text(
                    "Unduhan nunggu sampai koneksi Wi-Fi",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = wifiOnly, onCheckedChange = { store.setWifiOnly(it) })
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
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("Tentang")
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
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

private fun shareText(context: Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, title)) }
}
