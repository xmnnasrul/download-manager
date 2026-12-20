package com.down.app.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.down.app.core.RustCore
import com.down.app.service.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class DownloadRepository private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val jobs = ConcurrentHashMap<Long, kotlinx.coroutines.Job>()
    private val autoRetries = ConcurrentHashMap<Long, Int>()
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
        restoreState()
        // Simpan antrean (debounce) supaya entri dan progres tetap ada setelah app ditutup.
        scope.launch {
            _items.collectLatest { list ->
                delay(400)
                saveState(list)
            }
        }
    }

    private fun stateFile(): File = File(context.filesDir, "downloads/state.json")

    private fun restoreState() {
        val text = runCatching { stateFile().readText() }.getOrNull() ?: return
        val restored = runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).mapNotNull { index ->
                val o = arr.optJSONObject(index) ?: return@mapNotNull null
                DownloadItem(
                    id = o.optLong("id"),
                    url = o.optString("url"),
                    pageUrl = o.optString("pageUrl"),
                    title = o.optString("title"),
                    kind = runCatching { MediaKind.valueOf(o.optString("kind")) }
                        .getOrDefault(MediaKind.VIDEO),
                    status = runCatching { DownloadStatus.valueOf(o.optString("status")) }
                        .getOrDefault(DownloadStatus.FAILED),
                    progress = o.optLong("progress"),
                    total = o.optLong("total", -1),
                    segmentsDone = o.optLong("segmentsDone"),
                    segmentsTotal = o.optLong("segmentsTotal"),
                    filePath = if (o.isNull("filePath")) null else o.optString("filePath"),
                    error = if (o.isNull("error")) null else o.optString("error"),
                    isHls = o.optBoolean("isHls"),
                    isDash = o.optBoolean("isDash"),
                    waitingForWifi = o.optBoolean("waitingForWifi"),
                    dashVideoIndex = if (o.isNull("dashVideoIndex")) null else o.optInt("dashVideoIndex"),
                    audioOnly = o.optBoolean("audioOnly"),
                )
            }
        }.getOrDefault(emptyList())
        if (restored.isEmpty()) return
        // Yang tadi sedang jalan dianggap antre lagi; file .part dipakai buat resume.
        val resumed = restored.map {
            if (it.status == DownloadStatus.RUNNING) it.copy(status = DownloadStatus.QUEUED) else it
        }
        _items.value = resumed
        val pending = resumed.filter { it.status == DownloadStatus.QUEUED }
        if (pending.isNotEmpty()) {
            ensureService()
            pending.forEach { item ->
                jobs[item.id] = scope.launch { process(item.id) }
            }
        }
    }

    private fun saveState(list: List<DownloadItem>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("url", item.url)
                        put("pageUrl", item.pageUrl)
                        put("title", item.title)
                        put("kind", item.kind.name)
                        put("status", item.status.name)
                        put("progress", item.progress)
                        put("total", item.total)
                        put("segmentsDone", item.segmentsDone)
                        put("segmentsTotal", item.segmentsTotal)
                        put("filePath", item.filePath)
                        put("error", item.error)
                        put("isHls", item.isHls)
                        put("isDash", item.isDash)
                        put("waitingForWifi", item.waitingForWifi)
                        put("dashVideoIndex", item.dashVideoIndex)
                        put("audioOnly", item.audioOnly)
                    },
                )
            }
            stateFile().parentFile?.mkdirs()
            stateFile().writeText(arr.toString())
        }
    }

    private fun tempDir(): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }

    private fun tempFile(id: Long) = File(tempDir(), "$id.part")

    fun enqueue(media: MediaItem, dashVideoIndex: Int? = null): Long {
        val id = nextId.incrementAndGet()
        val isDash = media.url.contains(".mpd", true)
        val rawTitle = media.title.ifBlank { fileNameFromUrl(media.url) }
        val title = if (isDash) rawTitle.removeSuffix(".mpd").ifBlank { rawTitle } else rawTitle
        val isHls = !isDash && (media.kind == MediaKind.STREAM || media.url.contains(".m3u8", true))
        val item = DownloadItem(
            id = id,
            url = media.url,
            pageUrl = media.pageUrl,
            title = title,
            kind = media.kind,
            isHls = isHls,
            isDash = isDash,
            status = DownloadStatus.QUEUED,
            dashVideoIndex = dashVideoIndex,
            audioOnly = media.audioOnly,
        )
        _items.update { it + item }
        jobs[id] = scope.launch { process(id) }
        ensureService()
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
                fail(id, saveErrorMessage())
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
                when {
                    item.isDash -> downloadDash(id)
                    item.isHls -> downloadHls(id)
                    else -> downloadDirect(id)
                }
            } catch (ce: CancellationException) {
                if (find(id) != null) {
                    update(id) { it.copy(status = DownloadStatus.PAUSED, speed = 0) }
                }
                throw ce
            } catch (t: Throwable) {
                fail(id, t.message ?: "Error nggak dikenal")
            }
        }
        maybeAutoRetry(id)
    }

    /**
     * Gangguan jaringan sesaat dicoba ulang otomatis dengan backoff.
     * Error yang pasti (DRM, manifest rusak, storage) nggak diulang.
     */
    private fun maybeAutoRetry(id: Long) {
        val item = find(id) ?: return
        if (item.status != DownloadStatus.FAILED) return
        val message = item.error.orEmpty()
        if (PERMANENT_ERRORS.any { message.contains(it, true) }) return
        val attempt = autoRetries[id] ?: 0
        if (attempt >= MAX_AUTO_RETRY) return
        autoRetries[id] = attempt + 1
        update(id) {
            it.copy(
                status = DownloadStatus.QUEUED,
                error = "Koneksi bermasalah, coba lagi otomatis (${attempt + 1}/$MAX_AUTO_RETRY)",
            )
        }
        scope.launch {
            delay(1000L * (attempt + 1) * (attempt + 1))
            // Cek lagi setelah delay: user bisa pause/resume selama nunggu.
            if (find(id)?.status == DownloadStatus.QUEUED && jobs[id]?.isActive != true) {
                jobs[id] = launch { process(id) }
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
            var lastTick = 0L
            var lastBytes = 0L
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
                val now = SystemClock.elapsedRealtime()
                var speed = 0L
                if (lastTick != 0L && now > lastTick) {
                    speed = (bytes - lastBytes) * 1000 / (now - lastTick)
                }
                if (now - lastTick > 400) {
                    lastTick = now
                    lastBytes = bytes
                }
                update(id) { it.copy(progress = bytes, segmentsDone = done, speed = speed) }
            }
        } finally {
            RustCore.nativeHlsClose(handle)
        }
        if (find(id)?.status == DownloadStatus.RUNNING) {
            complete(id, temp, ext)
        }
    }

    private suspend fun downloadDash(id: Long) {
        val item = find(id) ?: return
        val referer = if (item.pageUrl.startsWith("http")) item.pageUrl else ""
        val manifestFile = File(tempDir(), "$id.manifest.mpd")
        manifestFile.delete()
        if (!fetchUrl(item.url, manifestFile, referer)) {
            fail(id, "Manifest DASH nggak kebaca: ${RustCore.nativeLastError()}")
            return
        }
        val manifest = runCatching {
            parseDashManifest(manifestFile.readText(), item.url)
        }.getOrElse {
            manifestFile.delete()
            fail(id, "Manifest DASH tidak valid")
            return
        }
        manifestFile.delete()

        val video = manifest.videoOptions.getOrNull(item.dashVideoIndex ?: -1) ?: manifest.video
        val audio = manifest.audio
        if (video == null && audio == null) {
            fail(
                id,
                if (manifest.drmBlocked) "Video ini pakai DRM, nggak bisa diunduh"
                else "Nggak ada track video/audio yang bisa diunduh",
            )
            return
        }

        if (item.audioOnly && audio == null) {
            fail(id, "Track audio nggak ada di manifest ini")
            return
        }

        // File tunggal (SegmentBase): unduh apa adanya.
        if (!item.audioOnly && video?.singleFile == true && audio == null) {
            val temp = tempFile(id)
            if (!fetchUrl(video.segmentUrls.first(), temp, referer)) {
                fail(id, "Gagal ngunduh file DASH")
                return
            }
            complete(id, temp, "mp4")
            return
        }

        val dir = File(tempDir(), "${id}_dash").apply { mkdirs() }
        val tracks = if (item.audioOnly) listOfNotNull(audio) else listOfNotNull(video, audio)
        val segmentCount = tracks.sumOf {
            (if (it.initUrl != null) 1 else 0) + it.segmentUrls.size
        }
        update(id) { it.copy(segmentsTotal = segmentCount.toLong(), total = -1) }

        var done = 0L
        var bytes = 0L
        var lastTick = 0L
        var lastBytes = 0L
        fun report() {
            val now = SystemClock.elapsedRealtime()
            var speed = 0L
            if (lastTick != 0L && now > lastTick) {
                speed = (bytes - lastBytes) * 1000 / (now - lastTick)
            }
            if (now - lastTick > 400) {
                lastTick = now
                lastBytes = bytes
            }
            update(id) { it.copy(segmentsDone = done, progress = bytes, speed = speed) }
        }
        for (track in tracks) {
            val prefix = if (track.kind == DashKind.VIDEO) "v" else "a"
            val parts = mutableListOf<File>()
            if (track.initUrl != null) {
                val file = File(dir, "$prefix-init.m4s")
                if (!fetchSegment(track.initUrl, file, referer)) {
                    fail(id, "Segmen init DASH gagal diunduh")
                    return
                }
                parts += file
                done++
                bytes += file.length()
                report()
            }
            // Beberapa segmen sekaligus, hasil tetap disusun sesuai urutan.
            for (chunk in track.segmentUrls.withIndex().chunked(DASH_PARALLEL)) {
                val results = coroutineScope {
                    chunk.map { (index, url) ->
                        async(Dispatchers.IO) {
                            val file = File(dir, "$prefix-${"%05d".format(index)}.m4s")
                            if (fetchSegment(url, file, referer)) file else null
                        }
                    }.awaitAll()
                }
                for (file in results) {
                    if (file == null) {
                        fail(id, "Segmen DASH gagal diunduh")
                        return
                    }
                    parts += file
                    done++
                    bytes += file.length()
                }
                report()
            }
            val merged = File(dir, "$prefix-merged.mp4")
            if (!Mp4Muxer.concat(parts, merged)) {
                fail(id, "Gagal menggabungkan segmen DASH")
                return
            }
        }

        val inputs = listOfNotNull(
            File(dir, "v-merged.mp4").takeIf { it.exists() && it.length() > 0 },
            File(dir, "a-merged.mp4").takeIf { it.exists() && it.length() > 0 },
        )
        val finalFile = File(dir, "final.mp4")
        val ok = inputs.isNotEmpty() && Mp4Muxer.mux(inputs, finalFile)
        if (!ok) {
            fail(id, "Gagal menggabungkan track video dan audio DASH")
            return
        }
        if (find(id)?.status == DownloadStatus.RUNNING) {
            complete(id, finalFile, "mp4")
        }
        dir.deleteRecursively()
    }

    /** Unduh satu URL ke file, blocking di thread IO. */
    private fun fetchUrl(url: String, dest: File, referer: String): Boolean {
        val handle = RustCore.nativeDownloadCreate(url, dest.absolutePath, USER_AGENT, referer)
        if (handle < 0) return false
        try {
            while (true) {
                val n = RustCore.nativeDownloadNext(handle, 256L * 1024)
                if (n < 0) return false
                if (n == 0L) break
            }
        } finally {
            RustCore.nativeDownloadClose(handle)
        }
        return dest.exists() && dest.length() > 0
    }

    /** Unduh segmen dengan resume: file sementara `.part` dilanjutkan, lalu di-rename. */
    private suspend fun fetchSegment(url: String, dest: File, referer: String): Boolean {
        if (dest.exists() && dest.length() > 0) return true
        val part = File(dest.path + ".part")
        val handle = RustCore.nativeDownloadCreate(url, part.absolutePath, USER_AGENT, referer)
        if (handle < 0) return false
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = RustCore.nativeDownloadNext(handle, 256L * 1024)
                if (n < 0) return false
                if (n == 0L) break
            }
        } finally {
            RustCore.nativeDownloadClose(handle)
        }
        val renamed = part.renameTo(dest)
        if (renamed) {
            File(part.path + ".progress").delete()
            File(part.path + ".parts").delete()
        }
        return renamed
    }

    private fun complete(id: Long, temp: File, extOverride: String?) {
        val item = find(id) ?: return
        if (item.status != DownloadStatus.RUNNING) return
        var file = temp
        var ext = extOverride ?: extensionFor(item)
        // MPEG-TS di-remux ke MP4 biar bisa diputar di gallery/player bawaan.
        if (ext == "ts") {
            val mp4 = File(temp.parentFile, "${temp.nameWithoutExtension}_remux.mp4")
            if (Mp4Muxer.mux(listOf(temp), mp4)) {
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
            fail(id, saveErrorMessage())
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
        // Ingat URL-nya biar unduhan berikutnya bisa diwarnai kalau duplikat.
        SettingsStore.get(context).markDownloaded(item.url, item.audioOnly)
    }

    private fun publish(temp: File, displayName: String, mime: String): String? {
        // Folder pilihan user (SAF) menang; gagal = lapor, bukan diam-diam pindah folder.
        val customFolder = SettingsStore.get(context).saveFolder.value
        if (customFolder.isNotBlank()) {
            return publishToTree(Uri.parse(customFolder), temp, displayName, mime)
        }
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

    /** Pesan gagal simpan yang ngarah ke penyebabnya, bukan pesan generik. */
    private fun saveErrorMessage(): String =
        if (SettingsStore.get(context).saveFolder.value.isNotBlank()) {
            "Gagal nyimpen ke folder pilihan. Cek izin folder di Setelan > Folder simpan."
        } else {
            "Gagal nyimpen ke folder Download"
        }

    /** Tulis file ke folder pilihan user lewat SAF (tree URI). */
    private fun publishToTree(
        treeUri: Uri,
        temp: File,
        displayName: String,
        mime: String,
    ): String? {
        val resolver = context.contentResolver
        return try {
            val parent = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
            val docUri = DocumentsContract.createDocument(resolver, parent, mime, displayName)
                ?: return null
            val copied = runCatching {
                resolver.openOutputStream(docUri)?.use { out ->
                    temp.inputStream().use { it.copyTo(out) }
                } ?: error("Output stream kosong")
            }.isSuccess
            if (!copied) {
                runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
                return null
            }
            temp.delete()
            docUri.toString()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Alasan kalau URL ini duplikat (masih di antrean atau pernah diunduh),
     * null kalau belum pernah. Dipakai UI buat konfirmasi sebelum enqueue.
     */
    fun duplicateReason(url: String, audioOnly: Boolean = false): String? {
        val existing = _items.value.firstOrNull {
            it.url == url && it.audioOnly == audioOnly && it.status != DownloadStatus.FAILED
        }
        if (existing != null) {
            return when (existing.status) {
                DownloadStatus.DONE -> "File ini sudah pernah diunduh."
                DownloadStatus.RUNNING -> "File ini masih diunduh."
                DownloadStatus.PAUSED -> "Unduhan file ini sedang dijeda."
                DownloadStatus.QUEUED -> "File ini sudah ada di antrean."
                DownloadStatus.FAILED -> null
            }
        }
        if (SettingsStore.get(context).isDownloaded(url, audioOnly)) {
            return "URL ini pernah diunduh sebelumnya."
        }
        return null
    }

    fun pause(id: Long) {
        val job = jobs[id]
        if (job != null && job.isActive) {
            job.cancel()
        } else {
            // Nggak ada job aktif (mis. lagi jeda sebelum retry): tandai manual.
            update(id) { if (it.status == DownloadStatus.QUEUED) it.copy(status = DownloadStatus.PAUSED) else it }
        }
    }

    fun resume(id: Long) {
        val item = find(id) ?: return
        if (item.status == DownloadStatus.DONE || item.status == DownloadStatus.RUNNING) return
        autoRetries.remove(id)
        update(id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        jobs[id] = scope.launch { process(id) }
        ensureService()
    }

    fun retry(id: Long) {
        autoRetries.remove(id)
        update(id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        val item = find(id) ?: return
        if (item.status == DownloadStatus.QUEUED) {
            jobs[id] = scope.launch { process(id) }
            ensureService()
        }
    }

    fun pauseAll() {
        _items.value
            .filter { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }
            .forEach { pause(it.id) }
    }

    fun resumeAll() {
        _items.value
            .filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
            .forEach { resume(it.id) }
    }

    fun remove(id: Long) {
        val job = jobs.remove(id)
        autoRetries.remove(id)
        _items.update { list -> list.filterNot { it.id == id } }
        scope.launch {
            job?.cancelAndJoin()
            val temp = tempFile(id)
            temp.delete()
            File("${temp.path}.progress").delete()
            File("${temp.path}.parts").delete()
            File(tempDir(), "${id}_dash").deleteRecursively()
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

        private const val MAX_AUTO_RETRY = 2
        private const val DASH_PARALLEL = 4
        private val PERMANENT_ERRORS = listOf(
            "DRM", "tidak valid", "Playlist kosong", "nyimpen",
            "Tidak ada track", "penuh",
        )

        @Volatile
        private var instance: DownloadRepository? = null

        fun get(context: Context): DownloadRepository =
            instance ?: synchronized(this) {
                instance ?: DownloadRepository(context.applicationContext).also { instance = it }
            }
    }
}
