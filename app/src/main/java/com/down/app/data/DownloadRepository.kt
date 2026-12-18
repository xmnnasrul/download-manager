package com.down.app.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import com.down.app.core.RustCore
import com.down.app.service.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class DownloadRepository private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val jobs = ConcurrentHashMap<Long, kotlinx.coroutines.Job>()
    private val nextId = AtomicLong(System.currentTimeMillis())
    private val semaphore = Semaphore(2)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    init {
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivity?.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = resumeWaiting()

                    override fun onCapabilitiesChanged(
                        network: Network,
                        caps: NetworkCapabilities,
                    ) {
                        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
                            resumeWaiting()
                        }
                    }
                },
            )
        }
    }

    private fun tempDir(): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }

    private fun tempFile(id: Long) = File(tempDir(), "$id.part")

    fun enqueue(media: MediaItem): Long {
        val id = nextId.incrementAndGet()
        val title = media.title.ifBlank { fileNameFromUrl(media.url) }
        val isHls = media.kind == MediaKind.STREAM || media.url.contains(".m3u8", true)
        val isDash = media.url.contains(".mpd", true)
        val item = DownloadItem(
            id = id,
            url = media.url,
            pageUrl = media.pageUrl,
            title = title,
            kind = media.kind,
            isHls = isHls,
            status = if (isDash) DownloadStatus.FAILED else DownloadStatus.QUEUED,
            error = if (isDash) "DASH (.mpd) belum didukung. Coba varian HLS kalau ada." else null,
        )
        _items.update { it + item }
        if (!isDash) {
            jobs[id] = scope.launch { process(id) }
            ensureService()
        }
        return id
    }

    /** Simpan file lokal (hasil tangkapan blob/MSE) sebagai unduhan selesai. */
    fun importLocalFile(file: File, title: String, mime: String): Long {
        val id = nextId.incrementAndGet()
        val size = file.length()
        _items.update {
            it + DownloadItem(
                id = id,
                url = file.toURI().toString(),
                pageUrl = "",
                title = title,
                kind = MediaKind.BLOB,
                status = DownloadStatus.RUNNING,
                progress = size,
                total = size,
            )
        }
        scope.launch {
            val saved = publish(file, sanitizeFileName(title), mime)
            if (saved != null) {
                update(id) { it.copy(status = DownloadStatus.DONE, filePath = saved) }
            } else {
                fail(id, "Gagal nyimpen file ke folder Download")
            }
        }
        return id
    }

    private suspend fun process(id: Long) {
        semaphore.withPermit {
            val item = find(id) ?: return
            if (item.status == DownloadStatus.DONE) return
            if (!canDownloadNow()) {
                update(id) { it.copy(status = DownloadStatus.QUEUED, waitingForWifi = true) }
                return
            }
            update(id) { it.copy(status = DownloadStatus.RUNNING, error = null, speed = 0, waitingForWifi = false) }
            try {
                if (item.isHls) downloadHls(id) else downloadDirect(id)
            } catch (ce: CancellationException) {
                if (find(id) != null) {
                    update(id) { it.copy(status = DownloadStatus.PAUSED, speed = 0) }
                }
                throw ce
            } catch (t: Throwable) {
                fail(id, t.message ?: "Error nggak dikenal")
            }
        }
    }

    private suspend fun downloadDirect(id: Long) {
        val item = find(id) ?: return
        val temp = tempFile(id)
        val referer = if (item.pageUrl.startsWith("http")) item.pageUrl else ""
        val handle = RustCore.nativeDownloadCreate(
            item.url, temp.absolutePath, USER_AGENT, referer
        )
        if (handle < 0) {
            fail(id, "Nggak bisa konek ke server: ${RustCore.nativeLastError()}")
            return
        }
        try {
            val total = RustCore.nativeDownloadTotal(handle)
            update(id) { it.copy(total = total) }
            var lastTick = 0L
            var lastBytes = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = RustCore.nativeDownloadNext(handle, 256L * 1024)
                if (n < 0) {
                    fail(id, "Koneksi putus. Coba resume.")
                    return
                }
                if (n == 0L) break
                val written = RustCore.nativeDownloadWritten(handle)
                val now = SystemClock.elapsedRealtime()
                if (now - lastTick > 400) {
                    val speed = if (lastTick == 0L) 0 else (written - lastBytes) * 1000 / (now - lastTick)
                    update(id) { it.copy(progress = written, speed = speed) }
                    lastTick = now
                    lastBytes = written
                }
            }
        } finally {
            RustCore.nativeDownloadClose(handle)
        }
        if (find(id)?.status == DownloadStatus.RUNNING) {
            complete(id, temp, null)
        }
    }

    private suspend fun downloadHls(id: Long) {
        val item = find(id) ?: return
        val temp = tempFile(id)
        val referer = if (item.pageUrl.startsWith("http")) item.pageUrl else ""
        val handle = RustCore.nativeHlsCreate(
            item.url, temp.absolutePath, USER_AGENT, referer
        )
        if (handle < 0) {
            fail(id, "Playlist video nggak kebaca: ${RustCore.nativeLastError()}")
            return
        }
        var ext: String? = null
        try {
            val segments = RustCore.nativeHlsSegments(handle)
            update(id) { it.copy(segmentsTotal = segments) }
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = RustCore.nativeHlsNext(handle)
                if (n < 0) {
                    fail(id, "Ada segmen yang gagal diunduh")
                    return
                }
                if (n == 0L) {
                    ext = RustCore.nativeHlsMediaType(handle)
                    break
                }
                val done = RustCore.nativeHlsDone(handle)
                val bytes = RustCore.nativeHlsProgress(handle)
                update(id) { it.copy(progress = bytes, segmentsDone = done) }
            }
        } finally {
            RustCore.nativeHlsClose(handle)
        }
        if (find(id)?.status == DownloadStatus.RUNNING) {
            complete(id, temp, ext)
        }
    }

    private fun complete(id: Long, temp: File, extOverride: String?) {
        val item = find(id) ?: return
        if (item.status != DownloadStatus.RUNNING) return
        var file = temp
        var ext = extOverride ?: extensionFor(item)
        // MPEG-TS di-remux ke MP4 biar bisa diputar di gallery/player bawaan.
        if (ext == "ts") {
            val mp4 = File(temp.parentFile, "${temp.nameWithoutExtension}_remux.mp4")
            if (remuxTsToMp4(temp, mp4)) {
                temp.delete()
                file = mp4
                ext = "mp4"
            }
        }
        val size = file.length()
        val display = sanitizeFileName(item.title).let {
            if (it.endsWith(".$ext", true)) it else "$it.$ext"
        }
        val saved = publish(file, display, mimeFor(ext))
        if (saved == null) {
            fail(id, "Gagal nyimpen ke folder Download")
            return
        }
        File("${temp.path}.progress").delete()
        File("${temp.path}.parts").delete()
        update(id) {
            it.copy(
                status = DownloadStatus.DONE,
                filePath = saved,
                progress = size,
                total = if (it.total > 0) it.total else size,
                speed = 0,
            )
        }
    }

    /** Remux MPEG-TS (H.264/AAC) jadi MP4 pakai API media bawaan Android. */
    private fun remuxTsToMp4(src: File, dst: File): Boolean {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        return try {
            extractor = MediaExtractor().apply { setDataSource(src.absolutePath) }
            muxer = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                val outTrack = runCatching { muxer.addTrack(format) }.getOrNull() ?: continue
                trackMap[i] = outTrack
                extractor.selectTrack(i)
            }
            if (trackMap.isEmpty()) return false
            val buffer = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            muxer.start()
            var wrote = false
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val outTrack = trackMap[extractor.sampleTrackIndex]
                if (outTrack != null) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags =
                        if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                    muxer.writeSampleData(outTrack, buffer, info)
                    wrote = true
                }
                extractor.advance()
            }
            muxer.stop()
            muxer.release()
            muxer = null
            extractor.release()
            extractor = null
            wrote && dst.length() > 0
        } catch (_: Throwable) {
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            dst.delete()
            false
        }
    }

    private fun publish(temp: File, displayName: String, mime: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Down")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    temp.inputStream().use { it.copyTo(out) }
                } ?: return null
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                temp.delete()
                uri.toString()
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Down"
                ).apply { mkdirs() }
                val dest = File(dir, displayName)
                temp.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
                temp.delete()
                dest.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun pause(id: Long) {
        jobs[id]?.cancel()
    }

    fun resume(id: Long) {
        val item = find(id) ?: return
        if (item.status == DownloadStatus.DONE || item.status == DownloadStatus.RUNNING) return
        update(id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        jobs[id] = scope.launch { process(id) }
        ensureService()
    }

    fun retry(id: Long) {
        update(id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        val item = find(id) ?: return
        if (item.status == DownloadStatus.QUEUED) {
            jobs[id] = scope.launch { process(id) }
            ensureService()
        }
    }

    fun remove(id: Long) {
        val job = jobs.remove(id)
        _items.update { list -> list.filterNot { it.id == id } }
        scope.launch {
            job?.cancelAndJoin()
            val temp = tempFile(id)
            temp.delete()
            File("${temp.path}.progress").delete()
            File("${temp.path}.parts").delete()
        }
    }

    private fun canDownloadNow(): Boolean {
        if (!SettingsStore.get(context).wifiOnly.value) return true
        val manager = connectivity ?: return true
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun resumeWaiting() {
        if (!canDownloadNow()) return
        _items.value.filter { it.status == DownloadStatus.QUEUED }.forEach { item ->
            if (jobs[item.id]?.isActive != true) {
                update(item.id) { it.copy(error = null, waitingForWifi = false) }
                jobs[item.id] = scope.launch { process(item.id) }
            }
        }
        if (_items.value.any {
                it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING
            }
        ) {
            ensureService()
        }
    }

    /** Cek ulang antrean, mis. setelah setelan "cuma Wi-Fi" diubah. */
    fun kick() = resumeWaiting()

    fun clearFinished() {
        _items.update { list -> list.filterNot { it.status == DownloadStatus.DONE || it.status == DownloadStatus.FAILED } }
    }

    private fun update(id: Long, transform: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun find(id: Long): DownloadItem? = _items.value.firstOrNull { it.id == id }

    private fun fail(id: Long, message: String) {
        update(id) { it.copy(status = DownloadStatus.FAILED, error = message, speed = 0) }
    }

    private fun ensureService() {
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }

    private fun fileNameFromUrl(url: String): String {
        val seg = Uri.parse(url).lastPathSegment ?: "media"
        return Uri.decode(seg).substringBefore('?').ifBlank { "media" }
    }

    private fun extensionFor(item: DownloadItem): String {
        val fromUrl = urlExtension(item.url)
        if (fromUrl != null) return fromUrl
        return when (item.kind) {
            MediaKind.IMAGE -> "jpg"
            MediaKind.AUDIO -> "m4a"
            MediaKind.STREAM -> "ts"
            else -> "mp4"
        }
    }

    private fun urlExtension(url: String): String? {
        val seg = Uri.parse(url).lastPathSegment ?: return null
        val ext = seg.substringAfterLast('.', "").lowercase()
        return ext.takeIf {
            it in setOf("mp4", "webm", "m4a", "mp3", "ts", "jpg", "jpeg", "png", "gif", "webp")
        }
    }

    private fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "ts" -> "video/mp2t"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> "application/octet-stream"
    }

    private fun sanitizeFileName(name: String): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        return clean.take(80).ifBlank { "media_${System.currentTimeMillis()}" }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

        @Volatile
        private var instance: DownloadRepository? = null

        fun get(context: Context): DownloadRepository =
            instance ?: synchronized(this) {
                instance ?: DownloadRepository(context.applicationContext).also { instance = it }
            }
    }
}
