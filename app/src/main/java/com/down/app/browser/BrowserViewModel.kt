package com.down.app.browser

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Base64
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebView.HitTestResult
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.down.app.core.RustCore
import com.down.app.core.isIncognitoProcess
import com.down.app.data.DownloadRepository
import com.down.app.data.HlsVariants
import com.down.app.data.MediaItem
import com.down.app.data.MediaKind
import com.down.app.data.Mp4Muxer
import com.down.app.ui.ThemeMode
import com.down.app.data.SettingsStore
import com.down.app.data.YoutubeExtractor
import com.down.app.data.parseDashManifest
import com.down.app.service.DownloadService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class TabUi(
    val id: Long,
    val title: String,
    val url: String,
    val incognito: Boolean,
    val mediaCount: Int,
    val blocked: Int,
)

data class BrowserUi(
    val tabs: List<TabUi> = emptyList(),
    val activeTabId: Long = 0,
    val activeUrl: String = "",
    val activeTitle: String = "",
    val incognito: Boolean = false,
    val loading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val media: List<MediaItem> = emptyList(),
    val blocked: Int = 0,
    val bookmarked: Boolean = false,
    val whitelisted: Boolean = false,
    val desktopMode: Boolean = false,
    val findVisible: Boolean = false,
    val findResult: String = "",
    val qualityPrompt: QualityPrompt? = null,
    val duplicatePrompt: DuplicatePrompt? = null,
    val longPress: LongPressInfo? = null,
)

/** Satu pilihan kualitas. `dashVideoIndex` null berarti varian HLS (URL beda). */
data class QualityOption(
    val label: String,
    val url: String,
    val dashVideoIndex: Int? = null,
    val audioOnly: Boolean = false,
)

data class QualityPrompt(val item: MediaItem, val options: List<QualityOption>)

/** Konfirmasi sebelum mengunduh ulang URL yang sudah ada / pernah diunduh. */
data class DuplicatePrompt(
    val item: MediaItem,
    val dashVideoIndex: Int?,
    val reason: String,
)

data class LongPressInfo(
    val url: String,
    val isImage: Boolean,
    val downloadable: Boolean,
)

class BrowserViewModel(app: Application) : AndroidViewModel(app) {

    class Tab(val id: Long, val incognito: Boolean) {
        var webView: WebView? = null

        @Volatile
        var title: String = "Tab baru"

        @Volatile
        var url: String = ""

        @Volatile
        var pendingMainMedia: MediaItem? = null

        val media = LinkedHashMap<String, MediaItem>()
        val blocked = AtomicInteger(0)

        /** Host yang user-agent-nya sudah diterapkan di WebView tab ini. */
        var desktopAppliedHost: String? = null

        /** URL halaman asal kalau tab ini dibuka dari popup/target=_blank; null untuk tab biasa. */
        @Volatile
        var popupSource: String? = null
    }

    private data class BlobCapture(
        val file: File,
        val pageUrl: String,
        val tabId: Long,
        val track: String,
        @Volatile var size: Long = 0,
        @Volatile var done: Boolean = false,
    )

    private val context: Context = app.applicationContext
    private val store = SettingsStore.get(context)
    private val repository: DownloadRepository by lazy { DownloadRepository.get(context) }
    private val main = Handler(Looper.getMainLooper())
    private val blobExecutor = Executors.newSingleThreadExecutor()
    private val netExecutor = Executors.newSingleThreadExecutor()

    private val tabs = LinkedHashMap<Long, Tab>()
    private var nextTabId = 1L
    private var activeId = 0L
    private var restoring = false

    private val blobs = ConcurrentHashMap<String, BlobCapture>()
    private val pendingBlobs = ConcurrentHashMap<String, String>()
    /** URL blob yang minta diunduh tapi rekamannya belum selesai; diproses saat onBlobEnded. */
    private val pendingBlobDownloads = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val youtubeExtracted = ConcurrentHashMap<Long, String>()

    /** True kalau ViewModel ini jalan di proses incognito terpisah. */
    val isolatedIncognito: Boolean = isIncognitoProcess()

    private val _ui = MutableStateFlow(BrowserUi())
    val ui: StateFlow<BrowserUi> = _ui.asStateFlow()

    /** Dipancarkan saat activity incognito harus ditutup (misal tab terakhir ditutup). */
    private val _finish = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val finishEvents: SharedFlow<Unit> = _finish.asSharedFlow()

    private var lastPublish = 0L

    init {
        if (isolatedIncognito) {
            newTab(incognito = true, url = HOME_URL)
        } else {
            val (urls, activeIndex) = store.loadTabs()
            restoring = true
            if (urls.isEmpty()) {
                newTab(url = HOME_URL)
            } else {
                urls.take(MAX_RESTORED_TABS).forEach { newTab(url = it) }
            }
            restoring = false
            tabs.keys.toList().getOrNull(activeIndex)?.let { activeId = it }
            persistTabs()
            publish()
        }
    }

    // ---------- Tab management ----------

    fun newTab(incognito: Boolean = false, url: String? = null): Long {
        val tab = Tab(nextTabId++, incognito || isolatedIncognito)
        tabs[tab.id] = tab
        activeId = tab.id
        tab.url = url ?: HOME_URL
        val webView = createWebView(tab)
        tab.webView = webView
        webView.loadUrl(tab.url)
        persistTabs()
        publish()
        return tab.id
    }

    fun closeTab(id: Long) {
        val closedIndex = tabs.keys.toList().indexOf(id)
        val tab = tabs.remove(id) ?: return
        tab.webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            removeAllViews()
            destroy()
        }
        tab.webView = null
        clearBlobsForTab(id)
        youtubeExtracted.remove(id)
        if (tabs.isEmpty()) {
            if (isolatedIncognito) {
                // Tab terakhir di sesi incognito ditutup: akhiri activity-nya,
                // bukan buka tab incognito baru.
                _finish.tryEmit(Unit)
                return
            }
            newTab()
            return
        }
        if (activeId == id) {
            // Pilih tab tetangga (kanan dulu, kalau nggak ada baru kiri).
            val remaining = tabs.keys.toList()
            activeId = remaining.getOrNull(closedIndex) ?: remaining.last()
        }
        if (tab.incognito && tabs.values.none { it.incognito }) {
            wipeIncognitoData()
        }
        persistTabs()
        publish()
    }

    /** Tutup semua tab. Di sesi incognito activity berakhir, di sesi normal mulai tab baru. */
    fun closeAllTabs() {
        tabs.keys.toList().forEach { id ->
            val tab = tabs.remove(id) ?: return@forEach
            tab.webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            tab.webView = null
            clearBlobsForTab(id)
            youtubeExtracted.remove(id)
        }
        activeId = 0
        if (isolatedIncognito) {
            _finish.tryEmit(Unit)
            return
        }
        newTab()
    }

    fun selectTab(id: Long) {
        if (tabs.containsKey(id)) {
            activeId = id
            persistTabs()
            publish()
        }
    }

    fun webViewFor(id: Long): WebView? = tabs[id]?.webView

    fun clearIncognitoData() = wipeIncognitoData()

    /** Bersihkan semua jejak sesi incognito: cookie, storage, cache, form, auth. */
    fun wipeIncognitoData() {
        tabs.values.forEach { tab ->
            tab.webView?.apply {
                clearCache(true)
                clearHistory()
                clearFormData()
            }
        }
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(context).clearFormData()
        WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
    }

    // ---------- Navigation ----------

    fun loadUrl(input: String) {
        val tab = tabs[activeId] ?: return
        tab.webView?.loadUrl(normalizeUrl(input))
    }

    fun goBack() {
        tabs[activeId]?.webView?.let { if (it.canGoBack()) it.goBack() }
    }

    fun goForward() {
        tabs[activeId]?.webView?.let { if (it.canGoForward()) it.goForward() }
    }

    fun reload() {
        tabs[activeId]?.webView?.reload()
    }

    fun stopLoading() {
        tabs[activeId]?.webView?.stopLoading()
    }

    fun toggleAdblockForActiveSite() {
        val host = runCatching { Uri.parse(tabs[activeId]?.url ?: "").host }.getOrNull() ?: return
        store.setWhitelisted(host, !store.isWhitelisted(host))
        publish()
    }

    fun toggleBookmark() {
        val tab = tabs[activeId] ?: return
        if (!tab.url.startsWith("http")) return
        store.toggleBookmark(tab.url, tab.title)
        publish()
    }

    /** Simpan tab non-incognito biar kebuka lagi di sesi berikutnya. */
    private fun persistTabs() {
        if (isolatedIncognito || restoring) return
        val open = tabs.values.filterNot { it.incognito }
        if (open.isEmpty()) {
            store.saveTabs(emptyList(), 0)
            return
        }
        val activeIndex = open.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
        store.saveTabs(open.map { it.url.ifBlank { HOME_URL } }, activeIndex)
    }

    // ---------- Mode desktop per situs ----------

    fun toggleDesktopForActiveSite() {
        val tab = tabs[activeId] ?: return
        val host = runCatching { Uri.parse(tab.url).host }.getOrNull() ?: return
        store.setDesktop(host, !store.isDesktop(host))
        tab.desktopAppliedHost = host
        tab.webView?.settings?.userAgentString =
            if (store.isDesktop(host)) DESKTOP_UA else mobileUa()
        tab.webView?.reload()
        publish()
    }

    /** Terapkan user agent sesuai host halaman, reload sekali kalau berubah. */
    private fun syncDesktopMode(tab: Tab, url: String) {
        val host = runCatching { Uri.parse(url).host }.getOrNull() ?: return
        if (tab.desktopAppliedHost == host) return
        val webView = tab.webView ?: return
        tab.desktopAppliedHost = host
        val wantDesktop = store.isDesktop(host)
        val hasDesktopUa = webView.settings.userAgentString == DESKTOP_UA
        if (wantDesktop != hasDesktopUa) {
            webView.settings.userAgentString = if (wantDesktop) DESKTOP_UA else mobileUa()
            webView.reload()
        }
    }

    private fun mobileUa(): String =
        store.userAgent.ifBlank { WebSettings.getDefaultUserAgent(context) }

    // ---------- Cari di halaman ----------

    fun showFind() {
        _ui.value = _ui.value.copy(findVisible = true)
    }

    fun hideFind() {
        tabs[activeId]?.webView?.clearMatches()
        _ui.value = _ui.value.copy(findVisible = false, findResult = "")
    }

    fun findInPage(query: String) {
        val webView = tabs[activeId]?.webView ?: return
        if (query.isBlank()) {
            webView.clearMatches()
            _ui.value = _ui.value.copy(findResult = "")
            return
        }
        webView.findAllAsync(query)
    }

    fun findNext(forward: Boolean) {
        tabs[activeId]?.webView?.findNext(forward)
    }

    // ---------- Aksi kontekstual ----------

    fun dismissLongPress() {
        _ui.value = _ui.value.copy(longPress = null)
    }

    fun openLongPressInNewTab() {
        val info = _ui.value.longPress ?: return
        dismissLongPress()
        newTab(url = info.url)
    }

    fun downloadLongPress() {
        val info = _ui.value.longPress ?: return
        dismissLongPress()
        val kind = if (info.isImage) MediaKind.IMAGE else kindFor(info.url) ?: MediaKind.VIDEO
        downloadMedia(
            MediaItem(
                url = info.url,
                pageUrl = tabs[activeId]?.url ?: "",
                kind = kind,
                title = fileNameFromUrl(info.url),
                capturedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Link dari clipboard: media langsung masuk antrean, selain itu dibuka. */
    fun handleClipboardUrl(text: String) {
        val value = text.trim()
        if (value.isEmpty()) return
        val kind = if (value.startsWith("http")) kindFor(value) else null
        if (kind != null) {
            downloadMedia(
                MediaItem(
                    url = value,
                    pageUrl = tabs[activeId]?.url ?: "",
                    kind = kind,
                    title = fileNameFromUrl(value),
                    capturedAt = System.currentTimeMillis(),
                ),
            )
            main.post { Toast.makeText(context, "Link media masuk antrean", Toast.LENGTH_SHORT).show() }
        } else {
            loadUrl(value)
        }
    }

    // ---------- Media ----------

    /** Unduh banyak media sekaligus; yang duplikat dilewati biar nggak prompt satu-satu. */
    fun downloadAll(items: List<MediaItem>) {
        var skipped = 0
        items.forEach { item ->
            if (!item.isBlob && repository.duplicateReason(item.url, item.audioOnly) != null) {
                skipped++
            } else {
                downloadMedia(item)
            }
        }
        if (skipped > 0) {
            main.post {
                Toast.makeText(
                    context,
                    "$skipped media dilewati karena sudah ada",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** @return true kalau media benar-benar masuk antrean (bukan cuma buka prompt duplikat). */
    fun downloadMedia(item: MediaItem): Boolean {
        if (item.isBlob) {
            val captures = blobKeys(item.url).mapNotNull { blobs[it] }
            if (captures.isEmpty()) return false
            if (!isBlobDone(item.url)) {
                pendingBlobDownloads.add(item.url)
                main.post {
                    Toast.makeText(
                        context,
                        "Stream masih direkam, unduhan otomatis jalan saat selesai",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                return true
            }
            saveBlob(item, captures)
            return true
        }
        // HLS/DASH: tawarkan kualitas dulu kalau manifestnya punya beberapa varian.
        if (item.kind == MediaKind.STREAM && !isolatedIncognito &&
            (item.url.contains(".m3u8", true) || item.url.contains(".mpd", true))
        ) {
            netExecutor.execute {
                val options = runCatching { qualityOptions(item) }.getOrDefault(emptyList())
                main.post {
                    if (options.size > 1) {
                        _ui.value = _ui.value.copy(qualityPrompt = QualityPrompt(item, options))
                    } else {
                        enqueue(item)
                    }
                }
            }
            return true
        }
        return enqueue(item)
    }

    private fun enqueue(item: MediaItem, dashVideoIndex: Int? = null): Boolean {
        if (isolatedIncognito) {
            handOffUrl(item)
            return true
        }
        val reason = repository.duplicateReason(item.url, item.audioOnly)
        if (reason != null) {
            _ui.value = _ui.value.copy(duplicatePrompt = DuplicatePrompt(item, dashVideoIndex, reason))
            return false
        }
        repository.enqueue(item, dashVideoIndex)
        return true
    }

    fun dismissDuplicate() {
        _ui.value = _ui.value.copy(duplicatePrompt = null)
    }

    /** User tetap mau unduh walau URL-nya sudah pernah ada. */
    fun confirmDuplicate() {
        val prompt = _ui.value.duplicatePrompt ?: return
        _ui.value = _ui.value.copy(duplicatePrompt = null)
        repository.enqueue(prompt.item, prompt.dashVideoIndex)
        main.post { Toast.makeText(context, "Masuk antrean unduhan", Toast.LENGTH_SHORT).show() }
    }

    fun dismissQuality() {
        _ui.value = _ui.value.copy(qualityPrompt = null)
    }

    fun chooseQuality(option: QualityOption) {
        val prompt = _ui.value.qualityPrompt ?: return
        _ui.value = _ui.value.copy(qualityPrompt = null)
        val item = prompt.item
        val titled = item.copy(
            title = "${item.title} (${option.label})",
            audioOnly = option.audioOnly,
        )
        if (option.dashVideoIndex == null) {
            // Varian HLS/audio punya URL playlist sendiri.
            enqueue(titled.copy(url = option.url))
        } else {
            enqueue(titled, option.dashVideoIndex)
        }
    }

    /** Unduh cuma track audionya, hasilnya M4A. */
    fun downloadAudioOnly(item: MediaItem) {
        if (item.isBlob) {
            // Blob belum bisa dipisah tracknya di tahap ini; pakai jalur biasa.
            downloadMedia(item)
            return
        }
        val audioItem = item.copy(audioOnly = true, title = "${item.title} (audio)")
        enqueue(audioItem)
    }

    /** Daftar varian HLS atau representasi video DASH untuk manifest ini. */
    private fun qualityOptions(item: MediaItem): List<QualityOption> {
        val referer = if (item.pageUrl.startsWith("http")) item.pageUrl else ""
        val text = fetchText(item.url, referer) ?: return emptyList()
        if (item.url.contains(".mpd", true)) {
            val manifest = parseDashManifest(text, item.url)
            val videos = manifest.videoOptions.mapIndexed { index, track ->
                QualityOption(
                    label = qualityLabel(track.height, track.bandwidth, track.codecs),
                    url = item.url,
                    dashVideoIndex = index,
                )
            }
            val audio = if (manifest.audio != null) {
                listOf(QualityOption("Audio aja", item.url, audioOnly = true))
            } else {
                emptyList()
            }
            return videos + audio
        }
        val variants = parseHlsVariants(text, item.url)
        val audio = HlsVariants.audioPlaylist(text, item.url)
            ?.let { QualityOption("Audio aja", it, audioOnly = true) }
        return variants + listOfNotNull(audio)
    }

    private fun qualityLabel(height: Int, bandwidth: Long, fallback: String = "video"): String =
        buildString {
            if (height > 0) append("${height}p")
            if (bandwidth > 0) {
                if (isNotEmpty()) append(" • ")
                append(formatBitrate(bandwidth))
            }
            if (isEmpty()) append(fallback)
        }

    private fun formatBitrate(bandwidth: Long): String {
        val mbps = bandwidth / 1_000_000.0
        return if (mbps >= 1) String.format("%.1f Mbps", mbps)
        else "${bandwidth / 1000} kbps"
    }

    private fun parseHlsVariants(text: String, baseUrl: String): List<QualityOption> =
        HlsVariants.parse(text, baseUrl).map { QualityOption(it.label, it.url) }

    private fun fetchText(url: String, referer: String): String? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", mobileUa())
        if (referer.isNotEmpty()) conn.setRequestProperty("Referer", referer)
        CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
        conn.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()

    /** Proses incognito nggak punya akses ke antrean proses utama: kirim lewat service. */
    private fun handOffUrl(item: MediaItem) {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_ENQUEUE
            putExtra(DownloadService.EXTRA_URL, item.url)
            putExtra(DownloadService.EXTRA_PAGE_URL, item.pageUrl)
            putExtra(DownloadService.EXTRA_TITLE, item.title)
            putExtra(DownloadService.EXTRA_KIND, item.kind.name)
            putExtra(DownloadService.EXTRA_AUDIO_ONLY, item.audioOnly)
        }
        runCatching { context.startForegroundService(intent) }
        main.post { Toast.makeText(context, "Masuk antrean unduhan", Toast.LENGTH_SHORT).show() }
    }

    private fun handOffLocalFile(file: File, title: String) {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_ENQUEUE_LOCAL
            putExtra(DownloadService.EXTRA_PATH, file.absolutePath)
            putExtra(DownloadService.EXTRA_TITLE, title)
            putExtra(DownloadService.EXTRA_MIME, "video/mp4")
        }
        runCatching { context.startForegroundService(intent) }
        main.post { Toast.makeText(context, "Video disimpan ke antrean", Toast.LENGTH_SHORT).show() }
    }

    // ---------- WebView setup ----------

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: Tab): WebView {
        val webView = WebView(context)
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            val customUserAgent = store.userAgent
            if (customUserAgent.isNotBlank()) userAgentString = customUserAgent
        }
        applyWebTheme(webView)
        val initialHost = runCatching { Uri.parse(tab.url).host }.getOrNull()
        tab.desktopAppliedHost = initialHost
        if (initialHost != null && store.isDesktop(initialHost)) {
            webView.settings.userAgentString = DESKTOP_UA
        }
        if (tab.incognito) {
            webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            @Suppress("DEPRECATION")
            webView.settings.saveFormData = false
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, SNIFF_JS, setOf("*"))
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? = intercept(tab, request)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url != null) {
                    if (url != tab.url) {
                        // Jangan hapus media yang baru tertangkap milik halaman baru:
                        // subresource cepat (mis. server lokal) bisa datang sebelum onPageStarted.
                        val cutoff = System.currentTimeMillis() - 1500
                        synchronized(tab.media) {
                            tab.media.entries.removeAll { it.value.capturedAt < cutoff }
                        }
                    }
                    tab.pendingMainMedia?.let { item ->
                        if (item.url == url) {
                            synchronized(tab.media) { tab.media[item.url] = item }
                        }
                    }
                    tab.pendingMainMedia = null
                    tab.url = url
                }
                val current = _ui.value
                _ui.value = current.copy(loading = true, progress = 0)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null) tab.url = url
                tab.title = view.title ?: tab.title
                if (!tab.incognito && url != null) store.addHistory(url, view.title ?: url)
                injectAfterLoad(tab, view, url ?: tab.url)
                maybeExtractYoutube(tab, url ?: tab.url)
                syncDesktopMode(tab, url ?: tab.url)
                persistTabs()
                publish()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean {
                // Link target=_blank / window.open dari klik user jadi tab baru app.
                // Popup tanpa gesture (iklan) tetap ditolak.
                if (isDialog || !isUserGesture) return false
                val owner = tabs.values.firstOrNull { it.webView === view }
                val tab = Tab(nextTabId++, isolatedIncognito || owner?.incognito == true)
                tabs[tab.id] = tab
                // Sumber iklan popup harus URL halaman asal, bukan about:blank,
                // biar aturan $third-party/$document tetap kena.
                tab.popupSource = owner?.url
                tab.url = owner?.url ?: "about:blank"
                val newView = createWebView(tab)
                tab.webView = newView
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                transport.webView = newView
                resultMsg.sendToTarget()
                // Jangan ganti tab aktif di tengah callback WebView: melepas WebView
                // lama saat callback masih jalan bisa bikin prosesnya crash.
                main.post {
                    selectTab(tab.id)
                    persistTabs()
                    publish()
                }
                return true
            }

            override fun onCloseWindow(window: WebView) {
                val tab = tabs.values.firstOrNull { it.webView === window } ?: return
                main.post { closeTab(tab.id) }
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (tab.id == activeId) {
                    _ui.value = _ui.value.copy(progress = newProgress, loading = newProgress < 100)
                }
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    publishThrottled()
                }
            }
        }

        @Suppress("DEPRECATION")
        webView.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            if (tab.id == activeId) {
                _ui.value = _ui.value.copy(
                    findResult = if (numberOfMatches > 0) {
                        "${activeMatchOrdinal + 1}/$numberOfMatches"
                    } else {
                        "Nggak ketemu"
                    },
                )
            }
        }

        webView.setOnLongClickListener { v ->
            val hit = (v as WebView).hitTestResult
            val extra = hit.extra
            val linkType = hit.type == HitTestResult.SRC_ANCHOR_TYPE ||
                hit.type == HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
                hit.type == HitTestResult.IMAGE_TYPE
            if (linkType && !extra.isNullOrBlank()) {
                val image = hit.type == HitTestResult.IMAGE_TYPE
                _ui.value = _ui.value.copy(
                    longPress = LongPressInfo(
                        url = extra,
                        isImage = image,
                        downloadable = image || kindFor(extra) != null,
                    ),
                )
                true
            } else {
                false
            }
        }

        webView.addJavascriptInterface(MediaBridge(this, tab.id), "DownBridge")
        return webView
    }

    private fun intercept(tab: Tab, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        val host = request.url.host ?: ""
        val pageUrl = tab.url
        // Permintaan pertama dari tab popup: pakai URL halaman asal sebagai sumber.
        val popupStart = request.isForMainFrame && tab.popupSource != null
        val sourceUrl = if (popupStart) tab.popupSource ?: pageUrl else pageUrl
        if (popupStart) tab.popupSource = null

        if (store.adblockEnabled.value && !store.isWhitelisted(host)) {
            val type = resourceType(request, url)
            val shouldBlock = try {
                RustCore.nativeCheckAd(url, sourceUrl, type)
            } catch (_: Throwable) {
                false
            }
            if (shouldBlock) {
                tab.blocked.incrementAndGet()
                main.post { store.addBlocked(1) }
                publishThrottled()
                if (popupStart) {
                    // Popup yang isinya iklan langsung ditutup, bukan dibiarkan kosong.
                    main.post { if (tabs.containsKey(tab.id)) closeTab(tab.id) }
                }
                return WebResourceResponse(
                    "text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))
                )
            }
        }
        sniff(tab, url, pageUrl, request.isForMainFrame)
        return null
    }

    private fun sniff(tab: Tab, url: String, pageUrl: String, isMainFrame: Boolean = false) {
        if (!url.startsWith("http") || url.length > 2048) return
        val kind = kindFor(url) ?: return
        if (isMainFrame) {
            val item = MediaItem(
                url = url,
                pageUrl = pageUrl,
                kind = kind,
                title = fileNameFromUrl(url),
                capturedAt = System.currentTimeMillis(),
            )
            if (tab.url == url) {
                synchronized(tab.media) { tab.media[url] = item }
                publishThrottled()
            } else {
                tab.pendingMainMedia = item
            }
            return
        }
        synchronized(tab.media) {
            if (tab.media.size >= 150 || tab.media.containsKey(url)) return
            tab.media[url] = MediaItem(
                url = url,
                pageUrl = pageUrl,
                kind = kind,
                title = fileNameFromUrl(url),
                capturedAt = System.currentTimeMillis(),
            )
        }
        publishThrottled()
    }

    private fun kindFor(url: String): MediaKind? {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val full = url.lowercase()
        return when {
            path.endsWith(".m3u8") || path.endsWith(".mpd") -> MediaKind.STREAM
            path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".mkv") ||
                path.endsWith(".m4v") || path.endsWith(".mov") -> MediaKind.VIDEO
            path.endsWith(".m4a") || path.endsWith(".mp3") || path.endsWith(".aac") ||
                path.endsWith(".ogg") -> MediaKind.AUDIO
            path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") ||
                path.endsWith(".gif") || path.endsWith(".webp") -> MediaKind.IMAGE
            full.contains("videoplayback") || full.contains("mime=video") -> MediaKind.VIDEO
            full.contains("mime=audio") -> MediaKind.AUDIO
            else -> null
        }
    }

    /**
     * Tipe resource yang sebenarnya untuk mesin adblock. WebView kasih hint lewat
     * header Sec-Fetch-Dest; tanpa itu aturan ber-$script/$xhr/$image nggak pernah kena.
     */
    private fun resourceType(request: WebResourceRequest, url: String): String {
        if (request.isForMainFrame) return "document"
        val dest = request.requestHeaders["Sec-Fetch-Dest"]?.lowercase()
        return when (dest) {
            "script", "worker", "sharedworker", "serviceworker" -> "script"
            "style" -> "stylesheet"
            "image" -> "image"
            "font" -> "font"
            "audio", "video", "track" -> "media"
            "iframe", "frame" -> "subdocument"
            "empty" -> "xhr"
            "document" -> "document"
            else -> guessType(url)
        }
    }

    private fun guessType(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".css") -> "stylesheet"
            path.endsWith(".js") -> "script"
            path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                path.endsWith(".gif") || path.endsWith(".webp") || path.endsWith(".svg") -> "image"
            path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".m3u8") ||
                path.endsWith(".mpd") -> "media"
            path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") -> "font"
            else -> "other"
        }
    }

    /** Tema app (bisa dipaksa terang/gelap) dipakai juga oleh konten WebView. */
    private fun isAppDark(): Boolean = when (ThemeMode.fromId(store.themeMode.value)) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System ->
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
    }

    private fun applyWebTheme(webView: WebView) {
        val dark = isAppDark()
        webView.setBackgroundColor(if (dark) 0xFF0E0C15.toInt() else 0xFFFBF8FF.toInt())
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            // Isi halaman boleh digelapkan otomatis kalau situsnya nggak punya tema gelap sendiri.
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, true)
        }
    }

    /** Dipanggil setelah user ganti tema: perbarui WebView aktif dan muat ulang halamannya. */
    fun refreshTheme() {
        main.post {
            val view = tabs[activeId]?.webView ?: return@post
            applyWebTheme(view)
            if (view.url?.startsWith("http") == true) view.reload()
        }
    }

    private fun injectAfterLoad(tab: Tab, view: WebView, url: String) {
        if (!url.startsWith("http")) return
        applyWebTheme(view)
        val css = try {
            RustCore.nativeCosmeticCss(url)
        } catch (_: Throwable) {
            ""
        }
        if (css.isNotEmpty()) {
            view.evaluateJavascript(
                "(function(){var s=document.createElement('style');s.textContent='${jsEscape(css)}';" +
                    "document.documentElement.appendChild(s);})()",
                null,
            )
        }
        val script = try {
            RustCore.nativeCosmeticScript(url)
        } catch (_: Throwable) {
            ""
        }
        if (script.isNotEmpty()) view.evaluateJavascript(script, null)
        view.evaluateJavascript(SNIFF_JS, null)
    }

    // ---------- JS bridge callbacks ----------

    fun onJsMedia(tabId: Long, url: String, kind: String, pageUrl: String, playing: Boolean = false) {
        val tab = tabs[tabId] ?: return
        // Blob dari MSE ditangani jalur capture (addBlobMedia) yang punya file hasil rekaman;
        // menyimpan blob mentah di sini cuma bikin entry yang nggak bisa preview/unduh.
        if (url.startsWith("blob:")) return
        if (!url.startsWith("http")) return
        val mediaKind = when (kind) {
            "audio" -> MediaKind.AUDIO
            "image" -> MediaKind.IMAGE
            else -> MediaKind.VIDEO
        }
        var changed = false
        synchronized(tab.media) {
            val existing = tab.media[url]
            if (existing != null) {
                // URL yang sama muncul lagi saat user menekan play: tandai sudah diputar.
                if (playing && !existing.played) {
                    tab.media[url] = existing.copy(played = true)
                    changed = true
                }
                return@synchronized
            }
            tab.media[url] = MediaItem(
                url = url,
                pageUrl = pageUrl,
                kind = mediaKind,
                title = fileNameFromUrl(url),
                capturedAt = System.currentTimeMillis(),
                played = playing,
            )
            changed = true
        }
        if (changed) publishThrottled()
    }

    fun onBlobCreated(url: String, pageUrl: String) {
        pendingBlobs[url] = pageUrl
    }

    fun onBlobChunk(tabId: Long, url: String, data: String, mime: String) {
        val track = when {
            mime.startsWith("audio") -> "audio"
            mime.startsWith("video") -> "video"
            else -> "other"
        }
        val key = "$url|$track"
        val capture = blobs[key] ?: synchronized(this) {
            blobs[key] ?: run {
                val pageUrl = pendingBlobs[url] ?: ""
                val file = File(
                    blobDir(),
                    "blob_${System.currentTimeMillis()}_${url.hashCode().toUInt()}_$track.part",
                )
                BlobCapture(file, pageUrl, tabId, track).also { blobs[key] = it }
            }
        }
        blobExecutor.execute {
            try {
                val bytes = Base64.decode(data, Base64.DEFAULT)
                if (capture.size + bytes.size > MAX_BLOB) return@execute
                RandomAccessFile(capture.file, "rw").use { raf ->
                    raf.seek(capture.size)
                    raf.write(bytes)
                }
                capture.size += bytes.size
                publishMediaThrottled(tabId)
            } catch (_: Throwable) {
            }
        }
    }

    fun onBlobEnded(url: String) {
        val keys = blobKeys(url)
        keys.forEach { blobs[it]?.done = true }
        if (pendingBlobDownloads.remove(url)) {
            val captures = keys.mapNotNull { blobs[it] }
            if (captures.isNotEmpty()) {
                saveBlob(
                    MediaItem(
                        url = url,
                        pageUrl = captures.firstOrNull()?.pageUrl ?: "",
                        kind = MediaKind.BLOB,
                        title = "Video stream (selesai)",
                        isBlob = true,
                    ),
                    captures,
                )
            }
        }
        publishMediaThrottled(
            keys.firstNotNullOfOrNull { blobs[it]?.tabId } ?: activeId,
        )
    }

    /** Gabung track hasil rekaman blob jadi MP4 lalu masukkan ke daftar unduhan. */
    private fun saveBlob(item: MediaItem, captures: List<BlobCapture>) {
        blobExecutor.execute {
            val file = muxBlobFile(captures) ?: return@execute
            if (isolatedIncognito) {
                handOffLocalFile(file, item.title)
            } else {
                repository.importLocalFile(
                    file,
                    "${item.title}_${System.currentTimeMillis()}",
                    "video/mp4",
                )
            }
        }
    }

    fun onPageElements(tabId: Long, classes: String, ids: String) {
        val tab = tabs[tabId] ?: return
        val url = tab.url
        if (!url.startsWith("http")) return
        val css = try {
            RustCore.nativeCosmeticGeneric(url, classes, ids)
        } catch (_: Throwable) {
            ""
        }
        if (css.isEmpty()) return
        main.post {
            tab.webView?.evaluateJavascript(
                "(function(){var s=document.createElement('style');s.textContent='${jsEscape(css)}';" +
                    "document.documentElement.appendChild(s);})()",
                null,
            )
        }
    }

    /** Sumber yang bisa diputar di preview: file hasil tangkapan blob kalau ada, selain itu URL asli. */
    fun previewSource(item: MediaItem): String {
        if (item.isBlob) {
            val file = mainCapture(item.url)?.file
            if (file != null && file.exists() && file.length() > 0) return "file://${file.absolutePath}"
        }
        return item.url
    }

    private fun addBlobMedia(tabId: Long, url: String) {
        val tab = tabs[tabId] ?: return
        val main = mainCapture(url) ?: return
        synchronized(tab.media) {
            tab.media[url] = MediaItem(
                url = url,
                pageUrl = main.pageUrl.ifBlank { tab.url },
                kind = MediaKind.BLOB,
                title = "Video stream ${if (isBlobDone(url)) "(selesai)" else "(rekam)"}".trim(),
                size = totalBlobSize(url),
                isBlob = true,
                capturedAt = System.currentTimeMillis(),
            )
        }
    }

    private fun blobKeys(url: String): List<String> = blobs.keys.filter { it.startsWith("$url|") }

    private fun mainCapture(url: String): BlobCapture? {
        val captures = blobKeys(url).mapNotNull { blobs[it] }
        return captures.firstOrNull { it.track == "video" } ?: captures.firstOrNull()
    }

    private fun totalBlobSize(url: String): Long =
        blobKeys(url).sumOf { blobs[it]?.size ?: 0L }

    private fun isBlobDone(url: String): Boolean {
        val captures = blobKeys(url).mapNotNull { blobs[it] }
        return captures.isNotEmpty() && captures.all { it.done }
    }

    private fun publishMediaThrottled(tabId: Long) {
        if (tabId != activeId) return
        blobs.keys.map { it.substringBeforeLast('|') }.distinct().forEach { url ->
            addBlobMedia(tabId, url)
        }
        publishThrottled()
    }

    // ---------- Publishing UI state ----------

    private fun publishThrottled() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            val now = SystemClock.uptimeMillis()
            if (now - lastPublish >= 250) {
                lastPublish = now
                publish()
            }
        } else {
            main.post { publishThrottled() }
        }
    }

    private fun publish() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { publish() }
            return
        }
        val tab = tabs[activeId]
        val current = _ui.value
        val webView = tab?.webView
        _ui.value = BrowserUi(
            tabs = tabs.values.map {
                TabUi(it.id, it.title, it.url, it.incognito, it.media.size, it.blocked.get())
            },
            activeTabId = activeId,
            activeUrl = tab?.url ?: "",
            activeTitle = tab?.title ?: "",
            incognito = tab?.incognito ?: false,
            loading = current.loading,
            progress = current.progress,
            canGoBack = webView?.canGoBack() ?: false,
            canGoForward = webView?.canGoForward() ?: false,
            media = tab?.let { mediaSnapshot(it) } ?: emptyList(),
            blocked = tab?.blocked?.get() ?: 0,
            bookmarked = tab?.url?.let { store.isBookmarked(it) } ?: false,
            whitelisted = runCatching { Uri.parse(tab?.url ?: "").host }.getOrNull()
                ?.let { store.isWhitelisted(it) } ?: false,
            desktopMode = runCatching { Uri.parse(tab?.url ?: "").host }.getOrNull()
                ?.let { store.isDesktop(it) } ?: false,
            findVisible = current.findVisible,
            findResult = current.findResult,
            qualityPrompt = current.qualityPrompt,
            duplicatePrompt = current.duplicatePrompt,
            longPress = current.longPress,
        )
    }

    private fun mediaSnapshot(tab: Tab): List<MediaItem> = synchronized(tab.media) {
        tab.media.values.map { item ->
            if (item.isBlob) item.copy(size = totalBlobSize(item.url).takeIf { it > 0 } ?: item.size) else item
        }.sortedWith(
            compareByDescending<MediaItem> { it.played }
                .thenByDescending { it.kind == MediaKind.STREAM || it.kind == MediaKind.VIDEO || it.kind == MediaKind.BLOB }
        )
    }

    // ---------- Helpers ----------

    /** Gabungkan track video/audio hasil tangkapan MSE jadi satu MP4 yang bisa diputar. */
    private fun muxBlobFile(captures: List<BlobCapture>): File? {
        val dest = File(blobDir(), "blob_final_${System.currentTimeMillis()}.mp4")
        val ok = runCatching { Mp4Muxer.mux(captures.map { it.file }, dest) }.getOrDefault(false)
        if (!ok || !dest.exists() || dest.length() == 0L) {
            dest.delete()
            val source = captures.firstOrNull { it.track == "video" } ?: captures.first()
            runCatching { source.file.copyTo(dest, overwrite = true) }
        }
        return dest.takeIf { it.exists() && it.length() > 0 }
    }

    private fun blobDir(): File = File(context.cacheDir, "blobs").apply { mkdirs() }

    private fun clearBlobsForTab(tabId: Long) {
        val keys = blobs.filterValues { it.tabId == tabId }.keys
        keys.forEach { key ->
            blobs.remove(key)?.file?.delete()
        }
    }

    private fun normalizeUrl(input: String): String {
        val text = input.trim()
        if (text.isEmpty()) return HOME_URL
        if (text.startsWith("http://") || text.startsWith("https://") ||
            text.startsWith("file:") || text.startsWith("about:")
        ) return text
        return if (text.contains('.') && !text.contains(' ')) "https://$text"
        else "${store.searchUrlTemplate()}${Uri.encode(text)}"
    }

    private fun jsEscape(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n")

    private fun maybeExtractYoutube(tab: Tab, url: String) {
        val videoId = YoutubeExtractor.videoId(url) ?: return
        netExecutor.execute {
            runCatching {
                if (youtubeExtracted[tab.id] == videoId) return@execute
                val items = YoutubeExtractor.extract(videoId)
                if (items.isEmpty()) return@execute
                youtubeExtracted[tab.id] = videoId
                val page = "https://www.youtube.com/watch?v=$videoId"
                synchronized(tab.media) {
                    // Ganti hasil ekstraksi lama biar nggak numpuk tiap halaman reload.
                    tab.media.entries.removeAll {
                        it.value.pageUrl == page && it.value.title.startsWith("YouTube ")
                    }
                    items.forEach { tab.media[it.url] = it }
                }
                publishThrottled()
            }
        }
    }

    private fun fileNameFromUrl(url: String): String {
        val seg = Uri.parse(url).lastPathSegment ?: return url.take(40)
        return Uri.decode(seg).substringBefore('?').ifBlank { "media" }
    }

    override fun onCleared() {
        tabs.values.forEach { tab ->
            tab.webView?.apply {
                stopLoading()
                removeAllViews()
                destroy()
            }
        }
        tabs.clear()
        blobExecutor.shutdown()
        netExecutor.shutdown()
        super.onCleared()
    }

    companion object {
        const val HOME_URL = "https://www.google.com"
        private const val MAX_BLOB = 300L * 1024 * 1024
        private const val MAX_RESTORED_TABS = 8
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"

        private val SNIFF_JS = """
(function(){
  if (window.__downHooked) return; window.__downHooked = true;
  function send(u, k, playing) { try { DownBridge.mediaFound(u, k, location.href, !!playing); } catch(e) {} }
  // Popup iklan biasanya dipanggil tanpa interaksi user; popup dari klik user tetap jalan.
  var origOpen = window.open;
  window.open = function() {
    try {
      if (navigator.userActivation && !navigator.userActivation.isActive) return null;
    } catch(e) {}
    return origOpen.apply(window, arguments);
  };
  function b64(buf) {
    var bytes = new Uint8Array(buf), chunk = 0x8000, out = '';
    for (var i = 0; i < bytes.length; i += chunk) {
      out += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
    }
    return btoa(out);
  }
  var msUrl = new WeakMap();
  var origCreate = URL.createObjectURL;
  URL.createObjectURL = function(obj) {
    var u = origCreate.call(URL, obj);
    try { if (obj instanceof MediaSource) msUrl.set(obj, u); DownBridge.blobCreated(u, location.href); } catch(e) {}
    return u;
  };
  var origAdd = MediaSource.prototype.addSourceBuffer;
  MediaSource.prototype.addSourceBuffer = function(mime) {
    var sb = origAdd.call(this, mime);
    try { sb.__downBlob = msUrl.get(this) || ''; sb.__downMime = mime || ''; } catch(e) {}
    return sb;
  };
  var origAppend = SourceBuffer.prototype.appendBuffer;
  SourceBuffer.prototype.appendBuffer = function(data) {
    try {
      if (this.__downBlob) {
        if (data.byteLength <= 8388608) DownBridge.blobChunk(this.__downBlob, b64(data), this.__downMime || '');
      }
    } catch(e) {}
    return origAppend.call(this, data);
  };
  var origEnd = MediaSource.prototype.endOfStream;
  MediaSource.prototype.endOfStream = function() {
    try { var u = msUrl.get(this); if (u) DownBridge.blobEnded(u); } catch(e) {}
    return origEnd.apply(this, arguments);
  };
  function scan(force) {
    document.querySelectorAll('video,audio,source').forEach(function(el){
      var u = el.currentSrc || el.src;
      var playing = force || el.paused === false;
      if (u) send(u, el.tagName === 'AUDIO' ? 'audio' : 'video', playing);
    });
  }
  setInterval(function(){ scan(false); }, 2000); scan(false);
  var origPlay = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function() { scan(true); return origPlay.apply(this, arguments); };
  var lastPayload = '';
  function collect() {
    try {
      var cls = {}, ids = {};
      document.querySelectorAll('[class]').forEach(function(el){ el.classList.forEach(function(c){ cls[c] = 1; }); });
      document.querySelectorAll('[id]').forEach(function(el){ ids[el.id] = 1; });
      var c = Object.keys(cls).slice(0, 400).join('\n');
      var i = Object.keys(ids).slice(0, 400).join('\n');
      var payload = c + '|' + i;
      if (payload === lastPayload) return;
      lastPayload = payload;
      DownBridge.pageElements(c, i);
    } catch(e) {}
  }
  var collectTimer = 0;
  function scheduleCollect() {
    if (collectTimer) return;
    collectTimer = setTimeout(function(){ collectTimer = 0; collect(); }, 1500);
  }
  setTimeout(collect, 1500); setTimeout(collect, 5000);
  // Iklan yang muncul belakangan (SPA/infinite scroll) ikut dibersihkan.
  try {
    new MutationObserver(scheduleCollect).observe(document.documentElement, { childList: true, subtree: true });
  } catch(e) {}
})();
"""
    }
}

/** Objek yang diekspos ke JavaScript sebagai `DownBridge`. */
class MediaBridge(private val viewModel: BrowserViewModel, private val tabId: Long) {

    @JavascriptInterface
    fun mediaFound(url: String, kind: String, pageUrl: String, playing: Boolean) {
        viewModel.onJsMedia(tabId, url, kind, pageUrl, playing)
    }

    @JavascriptInterface
    fun blobCreated(url: String, pageUrl: String) {
        viewModel.onBlobCreated(url, pageUrl)
    }

    @JavascriptInterface
    fun blobChunk(url: String, data: String, mime: String) {
        viewModel.onBlobChunk(tabId, url, data, mime)
    }

    @JavascriptInterface
    fun blobEnded(url: String) {
        viewModel.onBlobEnded(url)
    }

    @JavascriptInterface
    fun pageElements(classes: String, ids: String) {
        viewModel.onPageElements(tabId, classes, ids)
    }
}
