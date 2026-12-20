package com.down.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("down_settings", Context.MODE_PRIVATE)

    private val _adblockEnabled = MutableStateFlow(prefs.getBoolean(KEY_ADBLOCK_ENABLED, true))
    val adblockEnabled: StateFlow<Boolean> = _adblockEnabled.asStateFlow()

    private val _whitelist = MutableStateFlow(prefs.getStringSet(KEY_WHITELIST, emptySet()) ?: emptySet())
    val whitelist: StateFlow<Set<String>> = _whitelist.asStateFlow()

    private val _filterUrls = MutableStateFlow(readList(KEY_FILTER_URLS).ifEmpty { DEFAULT_FILTER_URLS })
    val filterUrls: StateFlow<List<String>> = _filterUrls.asStateFlow()

    private val _lastFilterUpdate = MutableStateFlow(prefs.getLong(KEY_LAST_FILTER_UPDATE, 0L))
    val lastFilterUpdate: StateFlow<Long> = _lastFilterUpdate.asStateFlow()

    private val _ruleCount = MutableStateFlow(prefs.getInt(KEY_RULE_COUNT, 0))
    val ruleCount: StateFlow<Int> = _ruleCount.asStateFlow()

    private val _totalBlocked = MutableStateFlow(prefs.getLong(KEY_TOTAL_BLOCKED, 0L))
    val totalBlocked: StateFlow<Long> = _totalBlocked.asStateFlow()

    private val _history = MutableStateFlow(readHistory())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _bookmarks = MutableStateFlow(readBookmarks())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    private val _searchEngine = MutableStateFlow(prefs.getString(KEY_SEARCH_ENGINE, "google") ?: "google")
    val searchEngine: StateFlow<String> = _searchEngine.asStateFlow()

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, false))
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.getString(KEY_THEME_MODE, "system") ?: "system")
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _desktopHosts = MutableStateFlow(prefs.getStringSet(KEY_DESKTOP_HOSTS, emptySet()) ?: emptySet())
    val desktopHosts: StateFlow<Set<String>> = _desktopHosts.asStateFlow()

    private val _speedLimit = MutableStateFlow(prefs.getLong(KEY_SPEED_LIMIT, 0L))
    val speedLimit: StateFlow<Long> = _speedLimit.asStateFlow()

    private val _saveFolder = MutableStateFlow(prefs.getString(KEY_SAVE_FOLDER, "") ?: "")
    val saveFolder: StateFlow<String> = _saveFolder.asStateFlow()

    private val downloadedLock = Any()
    private val _downloadedUrls = MutableStateFlow(readDownloadedUrls())
    val downloadedUrls: StateFlow<List<String>> = _downloadedUrls.asStateFlow()

    var userAgent: String
        get() = prefs.getString(KEY_USER_AGENT, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_USER_AGENT, value).apply()
        }

    fun setAdblockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ADBLOCK_ENABLED, enabled).apply()
        _adblockEnabled.value = enabled
    }

    fun setWhitelisted(host: String, whitelisted: Boolean) {
        val next = _whitelist.value.toMutableSet().apply {
            if (whitelisted) add(host) else remove(host)
        }
        prefs.edit().putStringSet(KEY_WHITELIST, next).apply()
        _whitelist.value = next
    }

    fun isWhitelisted(host: String): Boolean = _whitelist.value.contains(host)

    fun addFilterUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty() || _filterUrls.value.contains(clean)) return
        val next = _filterUrls.value + clean
        prefs.edit().putString(KEY_FILTER_URLS, next.joinToString("\n")).apply()
        _filterUrls.value = next
    }

    fun removeFilterUrl(url: String) {
        val next = _filterUrls.value - url
        prefs.edit().putString(KEY_FILTER_URLS, next.joinToString("\n")).apply()
        _filterUrls.value = next
    }

    fun markFilterUpdated(ruleCount: Int) {
        val now = System.currentTimeMillis()
        prefs.edit().putLong(KEY_LAST_FILTER_UPDATE, now).putInt(KEY_RULE_COUNT, ruleCount).apply()
        _lastFilterUpdate.value = now
        _ruleCount.value = ruleCount
    }

    fun setRuleCount(ruleCount: Int) {
        prefs.edit().putInt(KEY_RULE_COUNT, ruleCount).apply()
        _ruleCount.value = ruleCount
    }

    fun addBlocked(count: Int) {
        val next = _totalBlocked.value + count
        prefs.edit().putLong(KEY_TOTAL_BLOCKED, next).apply()
        _totalBlocked.value = next
    }

    fun addHistory(url: String, title: String) {
        if (!url.startsWith("http")) return
        val entry = HistoryEntry(url, title.ifBlank { url }, System.currentTimeMillis())
        val next = (listOf(entry) + _history.value.filterNot { it.url == url }).take(300)
        _history.value = next
        persistHistory(next)
    }

    fun clearHistory() {
        _history.value = emptyList()
        persistHistory(emptyList())
    }

    fun toggleBookmark(url: String, title: String): Boolean {
        val existing = _bookmarks.value.firstOrNull { it.url == url }
        val next = if (existing != null) {
            _bookmarks.value - existing
        } else {
            _bookmarks.value + Bookmark(url, title.ifBlank { url })
        }
        _bookmarks.value = next
        persistBookmarks(next)
        return existing == null
    }

    fun removeBookmark(url: String) {
        val next = _bookmarks.value.filterNot { it.url == url }
        _bookmarks.value = next
        persistBookmarks(next)
    }

    fun clearBookmarks() {
        _bookmarks.value = emptyList()
        persistBookmarks(emptyList())
    }

    fun isBookmarked(url: String): Boolean = _bookmarks.value.any { it.url == url }

    fun setSearchEngine(id: String) {
        prefs.edit().putString(KEY_SEARCH_ENGINE, id).apply()
        _searchEngine.value = id
    }

    fun searchUrlTemplate(): String = when (_searchEngine.value) {
        "duckduckgo" -> "https://duckduckgo.com/?q="
        "bing" -> "https://www.bing.com/search?q="
        else -> "https://www.google.com/search?q="
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        _wifiOnly.value = enabled
    }

    fun setThemeMode(mode: String) {
        prefs.edit().putString(KEY_THEME_MODE, mode).apply()
        _themeMode.value = mode
    }

    fun setDesktop(host: String, enabled: Boolean) {
        val next = _desktopHosts.value.toMutableSet().apply {
            if (enabled) add(host) else remove(host)
        }
        prefs.edit().putStringSet(KEY_DESKTOP_HOSTS, next).apply()
        _desktopHosts.value = next
    }

    fun isDesktop(host: String): Boolean = _desktopHosts.value.contains(host)

    fun setSpeedLimit(bytesPerSec: Long) {
        prefs.edit().putLong(KEY_SPEED_LIMIT, bytesPerSec).apply()
        _speedLimit.value = bytesPerSec
    }

    /** Folder simpan pilihan user (tree URI SAF). Kosong = pakai Download/Down. */
    fun setSaveFolder(uri: String?) {
        val value = uri.orEmpty()
        prefs.edit().putString(KEY_SAVE_FOLDER, value).apply()
        _saveFolder.value = value
    }

    /**
     * Ingatan URL yang pernah diunduh buat deteksi duplikat.
     * Dibatasi [MAX_REMEMBERED_DOWNLOADS] biar prefs nggak membengkak.
     */
    fun markDownloaded(url: String, audioOnly: Boolean = false) {
        if (!url.startsWith("http")) return
        val key = if (audioOnly) "audio:$url" else url
        synchronized(downloadedLock) {
            val next = (listOf(key) + _downloadedUrls.value.filterNot { it == key })
                .take(MAX_REMEMBERED_DOWNLOADS)
            prefs.edit().putString(KEY_DOWNLOADED_URLS, next.joinToString("\n")).apply()
            _downloadedUrls.value = next
        }
    }

    fun isDownloaded(url: String, audioOnly: Boolean = false): Boolean {
        val key = if (audioOnly) "audio:$url" else url
        return _downloadedUrls.value.contains(key)
    }

    fun clearDownloadedUrls() {
        synchronized(downloadedLock) {
            prefs.edit().remove(KEY_DOWNLOADED_URLS).apply()
            _downloadedUrls.value = emptyList()
        }
    }

    /** Simpan tab yang kebuka biar bisa dipulihkan setelah app ditutup. */
    fun saveTabs(urls: List<String>, activeIndex: Int) {
        prefs.edit()
            .putString(KEY_SAVED_TABS, "$activeIndex\n" + urls.joinToString("\n"))
            .apply()
    }

    /** Return daftar URL tab dan index tab yang terakhir aktif. */
    fun loadTabs(): Pair<List<String>, Int> {
        val raw = prefs.getString(KEY_SAVED_TABS, null) ?: return emptyList<String>() to 0
        val lines = raw.split('\n')
        val active = lines.firstOrNull()?.toIntOrNull() ?: 0
        val urls = lines.drop(1).filter { it.startsWith("http") }
        return urls to active.coerceIn(0, (urls.size - 1).coerceAtLeast(0))
    }

    fun exportBookmarks(): String {
        val arr = JSONArray()
        _bookmarks.value.forEach { b -> arr.put(JSONObject().put("url", b.url).put("title", b.title)) }
        return arr.toString(2)
    }

    /** Gabungkan bookmark dari JSON. Return jumlah yang kebaca dari file. */
    fun importBookmarks(json: String): Int {
        val parsed = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").ifBlank { return@mapNotNull null }
                Bookmark(url, o.optString("title", url))
            }
        }.getOrDefault(emptyList())
        if (parsed.isEmpty()) return 0
        val merged = (_bookmarks.value + parsed).distinctBy { it.url }
        _bookmarks.value = merged
        persistBookmarks(merged)
        return parsed.size
    }

    fun exportFilterUrls(): String = _filterUrls.value.joinToString("\n")

    fun importFilterUrls(text: String) {
        val extra = text.split('\n')
            .map { it.trim() }
            .filter { it.startsWith("http") }
        if (extra.isEmpty()) return
        val next = (_filterUrls.value + extra).distinct()
        prefs.edit().putString(KEY_FILTER_URLS, next.joinToString("\n")).apply()
        _filterUrls.value = next
    }

    private fun readList(key: String): List<String> =
        prefs.getString(key, null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

    private fun readDownloadedUrls(): List<String> = readList(KEY_DOWNLOADED_URLS)

    private fun readHistory(): List<HistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryEntry(o.getString("url"), o.getString("title"), o.getLong("time"))
            }
        }.getOrDefault(emptyList())
    }

    private fun persistHistory(list: List<HistoryEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().put("url", e.url).put("title", e.title).put("time", e.timestamp))
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    private fun readBookmarks(): List<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Bookmark(o.getString("url"), o.getString("title"))
            }
        }.getOrDefault(emptyList())
    }

    private fun persistBookmarks(list: List<Bookmark>) {
        val arr = JSONArray()
        list.forEach { b -> arr.put(JSONObject().put("url", b.url).put("title", b.title)) }
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    companion object {
        val DEFAULT_FILTER_URLS = listOf(
            "https://easylist.to/easylist/easylist.txt",
            "https://easylist.to/easylist/easyprivacy.txt",
            "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt",
            "https://ublockorigin.github.io/uAssets/filters/filters.txt",
            "https://ublockorigin.github.io/uAssets/filters/badware.txt",
        )

        private const val KEY_ADBLOCK_ENABLED = "adblock_enabled"
        private const val KEY_WHITELIST = "whitelist"
        private const val KEY_FILTER_URLS = "filter_urls"
        private const val KEY_LAST_FILTER_UPDATE = "last_filter_update"
        private const val KEY_RULE_COUNT = "rule_count"
        private const val KEY_TOTAL_BLOCKED = "total_blocked"
        private const val KEY_HISTORY = "history"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_USER_AGENT = "user_agent"
        private const val KEY_SEARCH_ENGINE = "search_engine"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DESKTOP_HOSTS = "desktop_hosts"
        private const val KEY_SPEED_LIMIT = "speed_limit"
        private const val KEY_SAVE_FOLDER = "save_folder"
        private const val KEY_DOWNLOADED_URLS = "downloaded_urls"
        private const val KEY_SAVED_TABS = "saved_tabs"

        private const val MAX_REMEMBERED_DOWNLOADS = 500

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
    }
}
