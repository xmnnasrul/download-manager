package com.down.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.down.app.data.DownloadItem
import com.down.app.data.DownloadRepository
import com.down.app.data.DownloadStatus
import com.down.app.data.MediaKind
import java.io.File

@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    val repository = remember { DownloadRepository.get(context) }
    val items by repository.items.collectAsState()
    val active = items.count {
        it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
    }
    val paused = items.count { it.status == DownloadStatus.PAUSED }
    val done = items.count { it.status == DownloadStatus.DONE }
    val failed = items.count { it.status == DownloadStatus.FAILED }
    val running = items.filter { it.status == DownloadStatus.RUNNING }
    val totalSpeed = running.sumOf { it.speed }
    val anyRunningOrQueued = items.any {
        it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
    }
    val anyPaused = items.any { it.status == DownloadStatus.PAUSED }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Unduhan", style = MaterialTheme.typography.titleLarge)
                if (items.isNotEmpty()) {
                    Row {
                        Text(
                            buildString {
                                append("$active aktif")
                                if (paused > 0) append(" • $paused dijeda")
                                append(" • $done selesai")
                                if (failed > 0) append(" • $failed gagal")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (totalSpeed > 0) {
                            Text(
                                " • ${formatSpeed(totalSpeed)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            if (anyRunningOrQueued) {
                IconButton(onClick = { repository.pauseAll() }) {
                    Icon(Icons.Rounded.Pause, contentDescription = "Jeda semua")
                }
            } else if (anyPaused) {
                IconButton(onClick = { repository.resumeAll() }) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Lanjutkan semua")
                }
            }
            if (done + failed > 0) {
                IconButton(onClick = { repository.clearFinished() }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Bersihkan yang selesai")
                }
            }
        }
        if (items.isEmpty()) {
            EmptyDownloads()
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    DownloadRow(item, repository)
                }
            }
        }
    }
}

@Composable
private fun EmptyDownloads() {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("Belum ada unduhan", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "Buka situs di browser, terus ketuk tombol media buat nyimpen video.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DownloadRow(item: DownloadItem, repository: DownloadRepository) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    val isActive = item.status == DownloadStatus.RUNNING ||
        item.status == DownloadStatus.PAUSED ||
        item.status == DownloadStatus.QUEUED
    val fraction = when {
        item.segmentsTotal > 0 -> item.segmentsDone.toFloat() / item.segmentsTotal
        item.total > 0 -> item.progress.toFloat() / item.total
        else -> 0f
    }.coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(fraction, label = "progress-unduhan")
    val context = LocalContext.current
    val canOpen = item.status == DownloadStatus.DONE && item.filePath != null

    Card(
        onClick = {
            if (canOpen) openDownload(context, item) else expanded = !expanded
        },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when (item.kind) {
                            MediaKind.IMAGE -> Icons.Rounded.Image
                            MediaKind.AUDIO -> Icons.Rounded.MusicNote
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(3.dp))
                    StatusPill(item)
                }
                DownloadActions(item, repository, onDelete = { confirmDelete = true })
            }

            if (isActive) {
                Spacer(Modifier.height(10.dp))
                if (item.segmentsTotal > 0 || item.total > 0) {
                    LinearProgressIndicator(
                        progress = { animatedFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        progressText(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.total > 0 || item.segmentsTotal > 0) {
                        Text(
                            "${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            item.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    footerText(item),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Tutup detail" else "Detail",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(expanded) {
                Column {
                    HorizontalDivider(
                        Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    DetailBlock("URL", item.url)
                    if (item.total > 0) {
                        DetailLine("Ukuran total", formatSize(item.total))
                    }
                    if (item.segmentsTotal > 0) {
                        DetailLine("Segmen", "${item.segmentsDone}/${item.segmentsTotal}")
                    }
                    item.filePath?.let { DetailBlock("File", it) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Hapus unduhan?") },
            text = {
                Text(
                    when (item.status) {
                        DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.PAUSED ->
                            "Unduhan dibatalkan dan dihapus dari daftar."
                        DownloadStatus.DONE ->
                            "Dihapus dari daftar. File yang sudah tersimpan tetap ada di folder simpan."
                        DownloadStatus.FAILED -> "Entri yang gagal ini dihapus dari daftar."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        repository.remove(item.id)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun DownloadActions(
    item: DownloadItem,
    repository: DownloadRepository,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    when (item.status) {
        DownloadStatus.QUEUED, DownloadStatus.RUNNING -> FilledTonalIconButton(
            onClick = { repository.pause(item.id) },
        ) {
            Icon(Icons.Rounded.Pause, contentDescription = "Jeda")
        }
        DownloadStatus.PAUSED -> FilledTonalIconButton(
            onClick = { repository.resume(item.id) },
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Lanjut")
        }
        DownloadStatus.FAILED -> FilledTonalIconButton(
            onClick = { repository.retry(item.id) },
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = "Coba lagi")
        }
        DownloadStatus.DONE -> FilledTonalIconButton(
            onClick = { openDownload(context, item) },
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Buka")
        }
    }
    IconButton(onClick = onDelete) {
        Icon(Icons.Rounded.Delete, contentDescription = "Hapus")
    }
}

@Composable
private fun DetailBlock(label: String, value: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SelectionContainer {
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.padding(bottom = 2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp),
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StatusPill(item: DownloadItem) {
    val waiting = item.status == DownloadStatus.QUEUED && item.waitingForWifi
    val (bg, fg) = when {
        waiting -> MaterialTheme.colorScheme.tertiaryContainer to
            MaterialTheme.colorScheme.onTertiaryContainer
        item.status == DownloadStatus.RUNNING -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        item.status == DownloadStatus.QUEUED -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
        item.status == DownloadStatus.PAUSED -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
        item.status == DownloadStatus.DONE -> MaterialTheme.colorScheme.secondaryContainer to
            MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer to
            MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(color = bg, shape = CircleShape) {
        Text(
            if (waiting) "Nunggu Wi-Fi" else statusText(item.status),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
        )
    }
}

private fun statusText(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "Ngantre"
    DownloadStatus.RUNNING -> "Lagi diunduh"
    DownloadStatus.PAUSED -> "Dijeda"
    DownloadStatus.DONE -> "Selesai"
    DownloadStatus.FAILED -> "Gagal"
}

private fun progressText(item: DownloadItem): String = buildString {
    if (item.segmentsTotal > 0) {
        append("Segmen ${item.segmentsDone}/${item.segmentsTotal}")
        append(" • ")
        append(formatSize(item.progress))
    } else if (item.total > 0) {
        append(formatSize(item.progress))
        append(" / ")
        append(formatSize(item.total))
    } else {
        append(formatSize(item.progress))
    }
}

/** Baris ringkas di bawah kartu: kecepatan, sisa waktu, atau hasil akhir. */
private fun footerText(item: DownloadItem): String {
    val speed = formatSpeed(item.speed)
    return when (item.status) {
        DownloadStatus.RUNNING -> {
            val eta = etaText(item)
            when {
                speed.isEmpty() -> "Menghubungkan ke server..."
                eta != null -> "$speed • sisa $eta"
                else -> speed
            }
        }
        DownloadStatus.PAUSED -> "Dijeda"
        DownloadStatus.QUEUED ->
            if (item.waitingForWifi) "Nunggu koneksi Wi-Fi" else "Dalam antrean"
        DownloadStatus.DONE -> "${formatSize(item.progress)} tersimpan"
        DownloadStatus.FAILED -> "Gagal - ketuk buat lihat detail, coba lagi buat ulang"
    }
}

private fun etaText(item: DownloadItem): String? {
    if (item.speed <= 0 || item.total <= 0) return null
    val remaining = item.total - item.progress
    if (remaining <= 0) return null
    return formatDuration(remaining / item.speed)
}

private fun formatDuration(seconds: Long): String = when {
    seconds < 1 -> "<1 dtk"
    seconds < 60 -> "$seconds dtk"
    seconds < 3600 -> "${seconds / 60} mnt"
    else -> "${seconds / 3600} jam ${(seconds % 3600) / 60} mnt"
}

private fun openDownload(context: Context, item: DownloadItem) {
    val path = item.filePath
    if (path == null) {
        Toast.makeText(context, "File belum tersedia", Toast.LENGTH_SHORT).show()
        return
    }
    val uri: Uri = if (path.startsWith("content://")) {
        Uri.parse(path)
    } else {
        val file = File(path)
        if (!file.exists()) {
            Toast.makeText(context, "File nggak ditemukan", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }.getOrElse {
            Toast.makeText(context, "File nggak bisa dibuka", Toast.LENGTH_SHORT).show()
            return
        }
    }
    val ext = path.substringAfterLast('.', "").lowercase()
    val mime = when (ext) {
        "mp4", "m4v" -> "video/mp4"
        "ts" -> "video/mp2t"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> when (item.kind) {
            MediaKind.IMAGE -> "image/*"
            MediaKind.AUDIO -> "audio/*"
            else -> "video/*"
        }
    }
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "Nggak ada aplikasi buat buka file ini", Toast.LENGTH_SHORT).show()
    }
}
