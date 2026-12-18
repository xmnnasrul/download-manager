package com.down.app

import android.app.Application
import com.down.app.core.RustCore
import com.down.app.data.FilterListManager

class DownApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RustCore.nativeInit(this)
        val filters = FilterListManager.get(this)
        filters.loadCachedAndMaybeUpdate()
    }
}
