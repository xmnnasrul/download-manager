package com.down.app.core

/**
 * Jembatan ke core Rust (libdown_core.so).
 * Semua fungsi berat jalan di Rust; panggil dari thread IO, bukan main thread.
 */
object RustCore {
    init {
        System.loadLibrary("down_core")
    }

    @JvmStatic
    external fun nativeInit(context: android.content.Context)

    @JvmStatic
    external fun nativeSetFilters(rules: String): Int

    @JvmStatic
    external fun nativeCheckAd(url: String, sourceUrl: String, resourceType: String): Boolean

    @JvmStatic
    external fun nativeCosmeticCss(url: String): String

    @JvmStatic
    external fun nativeCosmeticScript(url: String): String

    @JvmStatic
    external fun nativeCosmeticGeneric(url: String, classes: String, ids: String): String

    @JvmStatic
    external fun nativeLastError(): String

    @JvmStatic
    external fun nativeDownloadCreate(url: String, path: String, userAgent: String, referer: String): Long

    @JvmStatic
    external fun nativeDownloadNext(handle: Long, maxBytes: Long): Long

    @JvmStatic
    external fun nativeDownloadTotal(handle: Long): Long

    @JvmStatic
    external fun nativeDownloadWritten(handle: Long): Long

    @JvmStatic
    external fun nativeDownloadClose(handle: Long): Long

    @JvmStatic
    external fun nativeSetSpeedLimit(bytesPerSec: Long)

    @JvmStatic
    external fun nativeHlsCreate(playlistUrl: String, outPath: String, userAgent: String, referer: String): Long

    @JvmStatic
    external fun nativeHlsNext(handle: Long): Long

    @JvmStatic
    external fun nativeHlsSegments(handle: Long): Long

    @JvmStatic
    external fun nativeHlsDone(handle: Long): Long

    @JvmStatic
    external fun nativeHlsProgress(handle: Long): Long

    @JvmStatic
    external fun nativeHlsMediaType(handle: Long): String

    @JvmStatic
    external fun nativeHlsClose(handle: Long): Long
}
