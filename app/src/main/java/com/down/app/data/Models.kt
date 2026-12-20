package com.down.app.data

enum class MediaKind { VIDEO, AUDIO, IMAGE, STREAM, BLOB }

data class MediaItem(
    val url: String,
    val pageUrl: String,
    val kind: MediaKind,
    val title: String,
    val size: Long? = null,
    val isBlob: Boolean = false,
    val mime: String? = null,
    val capturedAt: Long = 0L,
    /** Ambil track audio-nya saja, simpan sebagai M4A. */
    val audioOnly: Boolean = false,
    /** Terdeteksi dari elemen video/audio yang benar-benar diputar di halaman. */
    val played: Boolean = false,
)

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED }

data class DownloadItem(
    val id: Long,
    val url: String,
    val pageUrl: String,
    val title: String,
    val kind: MediaKind,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Long = 0,
    val total: Long = -1,
    val speed: Long = 0,
    val segmentsDone: Long = 0,
    val segmentsTotal: Long = 0,
    val filePath: String? = null,
    val error: String? = null,
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val waitingForWifi: Boolean = false,
    /** Representasi video DASH yang dipilih user, null = otomatis yang terbaik. */
    val dashVideoIndex: Int? = null,
    val audioOnly: Boolean = false,
)

data class HistoryEntry(val url: String, val title: String, val timestamp: Long)

data class Bookmark(val url: String, val title: String)
