# JNI bindings: nama kelas & method dipanggil native lewat symbol Java_com_down_app_core_RustCore_*
-keep class com.down.app.core.RustCore { *; }

# Method @JavascriptInterface dipanggil dari WebView lewat reflection
-keepclassmembers class com.down.app.browser.MediaBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# rustls-platform-verifier dipanggil dari core Rust lewat JNI, bukan dari Java/Kotlin,
# jadi R8 nggak bisa lihat pemakaiannya dan bakal membuang class-nya di build release.
# Tanpa ini, koneksi HTTPS dari Rust gagal: "failed to call native verifier".
-keep class org.rustls.platformverifier.** { *; }
