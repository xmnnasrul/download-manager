# JNI bindings: nama kelas & method dipanggil native lewat symbol Java_com_down_app_core_RustCore_*
-keep class com.down.app.core.RustCore { *; }

# Method @JavascriptInterface dipanggil dari WebView lewat reflection
-keepclassmembers class com.down.app.browser.MediaBridge {
    @android.webkit.JavascriptInterface <methods>;
}
