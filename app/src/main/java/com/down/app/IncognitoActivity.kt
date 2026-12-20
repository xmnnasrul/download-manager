package com.down.app

import android.os.Bundle
import android.content.res.Configuration
import android.view.WindowManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.down.app.browser.BrowserViewModel
import com.down.app.data.SettingsStore
import com.down.app.ui.BrowserScreen
import com.down.app.ui.DownTheme
import com.down.app.ui.SystemBars
import com.down.app.ui.ThemeMode
import com.down.app.ui.applyWebContentTheme
import com.down.app.ui.resolveDark

/**
 * Browser incognito yang jalan di proses terpisah. WebView di proses ini pakai
 * direktori data sendiri, jadi cookie, cache, dan storage-nya tidak bercampur
 * dengan sesi normal.
 */
class IncognitoActivity : ComponentActivity() {

    private var browserViewModel: BrowserViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Cegah screenshot dan preview di recent apps buat sesi incognito.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        synchronized(SUFFIX_LOCK) {
            if (!suffixSet) {
                WebView.setDataDirectorySuffix("incognito")
                suffixSet = true
            }
        }
        val initialMode = ThemeMode.fromId(SettingsStore.get(this).themeMode.value)
        applyWebContentTheme(
            when (initialMode) {
                ThemeMode.Dark -> true
                ThemeMode.Light -> false
                ThemeMode.System ->
                    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
            },
        )
        setContent {
            val store = remember { SettingsStore.get(this) }
            val themeMode by store.themeMode.collectAsState()
            val mode = ThemeMode.fromId(themeMode)
            val dark = mode.resolveDark()
            SystemBars(dark)
            LaunchedEffect(dark) { applyWebContentTheme(dark) }
            DownTheme(themeMode = mode) {
                val vm: BrowserViewModel = viewModel()
                browserViewModel = vm
                LaunchedEffect(vm) {
                    vm.finishEvents.collect { finish() }
                }
                Scaffold { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        BrowserScreen(vm)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        browserViewModel?.wipeIncognitoData()
        browserViewModel = null
        super.onDestroy()
    }

    private companion object {
        val SUFFIX_LOCK = Any()
        var suffixSet = false
    }
}
