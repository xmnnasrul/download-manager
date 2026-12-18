package com.down.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Extractor YouTube minimal lewat InnerTube player API.
 *
 * Cuma format yang URL-nya dikirim langsung yang diambil. Kalau YouTube
 * membalas URL terenkripsi (signatureCipher) atau butuh attestation, format itu
 * dilewati - app ini nggak mencoba membongkar mekanisme tersebut.
 */
object YoutubeExtractor {

    private data class Client(
        val name: String,
        val version: String,
        val sdk: Int?,
        val userAgent: String,
    )

    private val clients = listOf(
        Client(
            "ANDROID", "20.10.38", 30,
            "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
        ),
        Client(
            "IOS", "20.10.4", null,
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X)",
        ),
    )

    /** Ambil video id dari URL YouTube, null kalau bukan halaman video. */
    fun videoId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host == "youtu.be") {
            return uri.path?.trim('/')?.substringBefore('/')?.takeIf { it.length == 11 }
        }
        if (!host.endsWith("youtube.com") && !host.endsWith("youtube-nocookie.com")) return null
        uri.query.orEmpty()
            .split('&')
            .firstOrNull { it.startsWith("v=") }
            ?.substringAfter("v=")
            ?.takeIf { it.length == 11 }
            ?.let { return it }
        val path = uri.path ?: return null
        Regex("/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})").find(path)?.let {
            return it.groupValues[1]
        }
        return null
    }

    fun extract(videoId: String): List<MediaItem> {
        for (client in clients) {
            val json = runCatching { fetchPlayer(videoId, client) }.getOrNull() ?: continue
            val status = json.optJSONObject("playabilityStatus")?.optString("status")
            if (status != "OK") continue
            val items = parseFormats(json, videoId)
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private fun fetchPlayer(videoId: String, client: Client): JSONObject {
        val body = JSONObject().apply {
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", client.name)
                            put("clientVersion", client.version)
                            client.sdk?.let { put("androidSdkVersion", it) }
                            put("hl", "id")
                            put("gl", "ID")
                        },
                    )
                },
            )
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val conn = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", client.userAgent)
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val stream = conn.inputStream
            JSONObject(stream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun parseFormats(json: JSONObject, videoId: String): List<MediaItem> {
        val streaming = json.optJSONObject("streamingData") ?: return emptyList()
        val page = "https://www.youtube.com/watch?v=$videoId"
        val out = LinkedHashMap<String, MediaItem>()

        fun add(array: JSONArray?, adaptive: Boolean) {
            array ?: return
            for (i in 0 until array.length()) {
                val format = array.optJSONObject(i) ?: continue
                val url = format.optString("url")
                if (!url.startsWith("http")) continue
                val mime = format.optString("mimeType")
                val kind = if (mime.startsWith("audio/")) MediaKind.AUDIO else MediaKind.VIDEO
                val label = if (kind == MediaKind.AUDIO) {
                    format.optString("audioQuality").ifBlank { "audio" }
                } else {
                    format.optString("qualityLabel").ifBlank { "video" }
                }
                val suffix = when {
                    kind == MediaKind.AUDIO -> "audio"
                    adaptive -> "video aja"
                    else -> "video + audio"
                }
                out.putIfAbsent(
                    url,
                    MediaItem(
                        url = url,
                        pageUrl = page,
                        kind = kind,
                        title = "YouTube $label ($suffix)",
                        mime = mime.substringBefore(';').ifBlank { null },
                    ),
                )
            }
        }

        add(streaming.optJSONArray("formats"), adaptive = false)
        add(streaming.optJSONArray("adaptiveFormats"), adaptive = true)
        return out.values.toList()
    }
}
