package com.down.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.down.app.browser.BrowserViewModel
import com.down.app.data.SettingsStore
import com.down.app.ui.BrowserScreen
import com.down.app.ui.DownloadsScreen
import com.down.app.ui.DownTheme
import com.down.app.ui.SettingsScreen
import com.down.app.ui.SystemBars
import com.down.app.ui.ThemeMode
import com.down.app.ui.applyWebContentTheme
import com.down.app.ui.resolveDark

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    private var pendingUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNeededPermissions()
        pendingUrl = intent?.dataString
        // Pasang isLightTheme sebelum WebView pertama dibuat, biar konten web
        // langsung ikut tema yang dipilih (bukan tema sistem).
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
                DownRoot(pendingUrl, themeMode)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingUrl = intent.dataString
    }

    private fun requestNeededPermissions() {
        val wanted = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted += Manifest.permission.POST_NOTIFICATIONS
        }
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted += Manifest.permission.WRITE_EXTERNAL_STORAGE
        }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }
}

enum class Screen { Browser, Downloads, Settings }

@Composable
fun DownRoot(initialUrl: String? = null, themeMode: String = "system") {
    val browserViewModel: BrowserViewModel = viewModel()
    var screen by remember { mutableStateOf(Screen.Browser) }
    var lastTheme by remember { mutableStateOf(themeMode) }

    // Ganti tema saat app jalan: WebView perlu dimuat ulang supaya skema warnanya ikut.
    LaunchedEffect(themeMode) {
        if (themeMode != lastTheme) {
            lastTheme = themeMode
            browserViewModel.refreshTheme()
        }
    }

    // Back di tab lain balik ke browser dulu, bukan langsung keluar app.
    BackHandler(enabled = screen != Screen.Browser) { screen = Screen.Browser }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            screen = Screen.Browser
            browserViewModel.loadUrl(initialUrl)
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                NavigationBarItem(
                    selected = screen == Screen.Browser,
                    onClick = { screen = Screen.Browser },
                    icon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                    label = { Text("Browser") },
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                    ),
                )
                NavigationBarItem(
                    selected = screen == Screen.Downloads,
                    onClick = { screen = Screen.Downloads },
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    label = { Text("Unduhan") },
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                    ),
                )
                NavigationBarItem(
                    selected = screen == Screen.Settings,
                    onClick = { screen = Screen.Settings },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Setelan") },
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                Screen.Browser -> BrowserScreen(browserViewModel)
                Screen.Downloads -> DownloadsScreen()
                Screen.Settings -> SettingsScreen()
            }
        }
    }
}
