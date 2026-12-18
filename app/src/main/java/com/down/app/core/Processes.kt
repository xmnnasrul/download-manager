package com.down.app.core

import android.app.Application

/** True kalau kode jalan di proses incognito terpisah (`:incognito`). */
fun isIncognitoProcess(): Boolean = Application.getProcessName().endsWith(":incognito")
