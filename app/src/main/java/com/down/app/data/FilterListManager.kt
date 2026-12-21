package com.down.app.data

import android.content.Context
import com.down.app.core.RustCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class FilterListManager private constructor(private val context: Context) {

    private val settings = SettingsStore.get(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheFile = File(context.filesDir, "filters/combined.txt")
    private val versionFile = File(context.filesDir, "filters/version")

    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    /** Pakai cache lokal dulu (atau list bawaan), lalu update kalau basi. */
    fun loadCachedAndMaybeUpdate() {
        scope.launch {
            // Cache dari daftar sumber versi lama dibuang: rule-nya bisa beda jauh.
            val cacheVersion = runCatching { versionFile.readText().trim().toInt() }.getOrDefault(0)
            val cacheValid = cacheFile.exists() && cacheVersion == FILTER_VERSION
            val text = if (cacheValid) cacheFile.readText() else bundledRules()
            apply(text)
            // Filter list cepat basi, jadi dicek ulang tiap 24 jam.
            val fresh = cacheValid &&
                System.currentTimeMillis() - settings.lastFilterUpdate.value < 24L * 3600 * 1000
            if (!fresh) update(force = true)
        }
    }

    fun updateNow() {
        scope.launch { update(force = true) }
    }

    private suspend fun update(force: Boolean) {
        if (_updating.value) return
        _updating.value = true
        _status.value = "Lagi ambil filter list..."
        try {
            val urls = settings.filterUrls.value
            val builder = StringBuilder()
            var fetched = 0
            for (url in urls) {
                val text = fetch(url)
                if (text != null) {
                    builder.append(text).append('\n')
                    fetched++
                }
            }
            if (builder.isEmpty()) {
                _status.value = "Koneksi gagal, pakai filter bawaan"
                apply(bundledRules())
                return
            }
            cacheFile.parentFile?.mkdirs()
            cacheFile.writeText(builder.toString())
            versionFile.writeText(FILTER_VERSION.toString())
            apply(builder.toString())
            settings.markFilterUpdated(settings.ruleCount.value)
            _status.value = "Filter siap: $fetched/${urls.size} sumber ($fetched sumber)"
        } catch (t: Throwable) {
            _status.value = "Gagal update filter: ${t.message}"
            apply(if (cacheFile.exists()) cacheFile.readText() else bundledRules())
        } finally {
            _updating.value = false
        }
    }

    private fun apply(text: String) {
        val count = RustCore.nativeSetFilters(text)
        settings.setRuleCount(count)
    }

    private fun bundledRules(): String =
        context.assets.open("adblock-default.txt").bufferedReader().use { it.readText() }

    private fun fetch(url: String): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "Down/0.1 (+android)")
        if (conn.responseCode == 200) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else null
    } catch (_: Throwable) {
        null
    }

    companion object {
        /** Naikkan kalau daftar sumber filter berubah, biar cache lama dibuang. */
        private const val FILTER_VERSION = 2

        @Volatile
        private var instance: FilterListManager? = null

        fun get(context: Context): FilterListManager =
            instance ?: synchronized(this) {
                instance ?: FilterListManager(context.applicationContext).also { instance = it }
            }
    }
}
