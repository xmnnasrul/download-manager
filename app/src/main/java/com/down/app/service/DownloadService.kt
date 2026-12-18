package com.down.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.down.app.MainActivity
import com.down.app.R
import com.down.app.data.DownloadRepository
import com.down.app.data.DownloadStatus
import com.down.app.data.MediaItem
import com.down.app.data.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENQUEUE -> {
                val url = intent.getStringExtra(EXTRA_URL)
                if (!url.isNullOrBlank()) {
                    val kind = runCatching {
                        MediaKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "")
                    }.getOrDefault(MediaKind.VIDEO)
                    DownloadRepository.get(this).enqueue(
                        MediaItem(
                            url = url,
                            pageUrl = intent.getStringExtra(EXTRA_PAGE_URL) ?: "",
                            kind = kind,
                            title = intent.getStringExtra(EXTRA_TITLE) ?: "",
                            audioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false),
                        ),
                    )
                }
            }
            ACTION_ENQUEUE_LOCAL -> {
                val path = intent.getStringExtra(EXTRA_PATH)
                if (!path.isNullOrBlank()) {
                    DownloadRepository.get(this).importLocalFile(
                        File(path),
                        intent.getStringExtra(EXTRA_TITLE) ?: "media",
                        intent.getStringExtra(EXTRA_MIME) ?: "video/mp4",
                    )
                }
            }
            ACTION_PAUSE_ALL -> DownloadRepository.get(this).pauseAll()
            ACTION_RESUME_ALL -> DownloadRepository.get(this).resumeAll()
        }
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val initial = buildNotification("Menyiapkan unduhan...", 0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this, NOTIF_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, initial)
        }

        val repo = DownloadRepository.get(this)
        scope.launch {
            repo.items.collect { items ->
                val active = items.filter {
                    it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
                }
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val progress = active.sumOf { it.progress }
                val total = active.sumOf { if (it.total > 0) it.total else 0L }
                val text = if (active.size == 1) {
                    val item = active.first()
                    if (item.speed > 0) "${item.title} • ${formatSpeed(item.speed)}" else item.title
                } else {
                    "${active.size} file lagi diunduh"
                }
                runCatching {
                    NotificationManagerCompat.from(this@DownloadService)
                        .notify(NOTIF_ID, buildNotification(text, progress, total))
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String, progress: Long, total: Long): Notification {
        val intent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Down")
            .setContentText(text)
            .setContentIntent(intent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        builder.addAction(
            android.R.drawable.ic_media_pause,
            "Jeda semua",
            PendingIntent.getService(
                this, 10,
                Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
                flags,
            ),
        )
        builder.addAction(
            android.R.drawable.ic_media_play,
            "Lanjut semua",
            PendingIntent.getService(
                this, 11,
                Intent(this, DownloadService::class.java).setAction(ACTION_RESUME_ALL),
                flags,
            ),
        )
        if (total > 0) {
            builder.setProgress(100, ((progress * 100) / total).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        val kb = bytesPerSec / 1024.0
        return if (kb > 1024) String.format("%.1f MB/s", kb / 1024) else String.format("%.0f KB/s", kb)
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIF_ID = 1001

        const val ACTION_ENQUEUE = "com.down.app.action.ENQUEUE"
        const val ACTION_ENQUEUE_LOCAL = "com.down.app.action.ENQUEUE_LOCAL"
        const val ACTION_PAUSE_ALL = "com.down.app.action.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.down.app.action.RESUME_ALL"
        const val EXTRA_URL = "url"
        const val EXTRA_PAGE_URL = "page_url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_KIND = "kind"
        const val EXTRA_AUDIO_ONLY = "audio_only"
        const val EXTRA_PATH = "path"
        const val EXTRA_MIME = "mime"
    }
}
