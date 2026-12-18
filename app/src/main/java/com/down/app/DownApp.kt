package com.down.app

import android.app.Application
import com.down.app.core.RustCore
import com.down.app.data.FilterListManager
import com.down.app.data.SettingsStore

class DownApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RustCore.nativeInit(this)
        RustCore.nativeSetSpeedLimit(SettingsStore.get(this).speedLimit.value)
        val filters = FilterListManager.get(this)
        filters.loadCachedAndMaybeUpdate()
    }
}
