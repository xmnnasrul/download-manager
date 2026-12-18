package com.down.app.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Samakan warna status bar dan navigation bar dengan tema aplikasi. */
@Composable
fun SystemBars(dark: Boolean) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    LaunchedEffect(dark) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        window.navigationBarColor = if (dark) 0xFF16131F.toInt() else 0xFFF6F2FC.toInt()
    }
}
