package com.down.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Unduhan",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (items.any { it.status == DownloadStatus.DONE || it.status == DownloadStatus.FAILED }) {
                TextButton(onClick = { repository.clearFinished() }) {
                    Text("Bersihkan selesai")
                }
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Belum ada unduhan.\nBuka situs di browser, terus ketuk tombol media buat nyimpen video.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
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
private fun DownloadRow(item: DownloadItem, repository: DownloadRepository) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (item.kind == MediaKind.IMAGE) Icons.Default.Image else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        statusText(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when (item.status) {
                    DownloadStatus.QUEUED, DownloadStatus.RUNNING -> IconButton(onClick = { repository.pause(item.id) }) {
                        Icon(Icons.Default.Pause, contentDescription = "Jeda")
                    }
                    DownloadStatus.PAUSED -> IconButton(onClick = { repository.resume(item.id) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Lanjut")
                    }
                    DownloadStatus.FAILED -> IconButton(onClick = { repository.retry(item.id) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Coba lagi")
                    }
                    DownloadStatus.DONE -> IconButton(onClick = { openDownload(context, item) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Buka")
                    }
                }
                IconButton(onClick = { repository.remove(item.id) }) {
                    Icon(Icons.Default.Delete, contentDescription = "Hapus")
                }
            }
            if (item.status == DownloadStatus.RUNNING ||
                item.status == DownloadStatus.PAUSED ||
                item.status == DownloadStatus.QUEUED
            ) {
                Spacer(Modifier.height(8.dp))
                when {
                    item.segmentsTotal > 0 -> LinearProgressIndicator(
                        progress = { item.segmentsDone.toFloat() / item.segmentsTotal },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    item.total > 0 -> LinearProgressIndicator(
                        progress = { (item.progress.toFloat() / item.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    else -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(4.dp))
                Text(progressText(item), style = MaterialTheme.typography.bodySmall)
            }
            item.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun statusText(item: DownloadItem): String = when (item.status) {
    DownloadStatus.QUEUED -> "Ngantre"
    DownloadStatus.RUNNING -> buildString {
        append("Lagi diunduh")
        val speed = formatSpeed(item.speed)
        if (speed.isNotEmpty()) {
            append(" • ")
            append(speed)
        }
    }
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
        append(" (")
        append((item.progress * 100 / item.total).coerceIn(0, 100))
        append("%)")
    } else {
        append(formatSize(item.progress))
    }
}

private fun openDownload(context: Context, item: DownloadItem) {
    val path = item.filePath ?: return
    val uri: Uri = if (path.startsWith("content://")) {
        Uri.parse(path)
    } else {
        runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
        }.getOrNull() ?: return
    }
    val mime = when (path.substringAfterLast('.', "").lowercase()) {
        "mp4" -> "video/mp4"
        "ts" -> "video/mp2t"
        "webm" -> "video/webm"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> "*/*"
    }
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(intent) }
}
