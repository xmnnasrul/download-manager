package com.down.app.data

import java.net.URI

/** Satu varian kualitas dari master playlist HLS. */
data class HlsVariant(
    val label: String,
    val url: String,
    val height: Int,
    val bandwidth: Long,
)

/** Parser master playlist HLS (`#EXT-X-STREAM-INF`) buat pemilihan kualitas. */
object HlsVariants {

    fun parse(text: String, baseUrl: String): List<HlsVariant> {
        if (!text.contains("#EXT-X-STREAM-INF")) return emptyList()
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return emptyList()
        val lines = text.lines()
        val found = mutableListOf<HlsVariant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.substringAfter(':')
                val height = Regex("RESOLUTION=\\d+x(\\d+)")
                    .find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val bandwidth = Regex("BANDWIDTH=(\\d+)")
                    .find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                var j = i + 1
                while (j < lines.size && (lines[j].isBlank() || lines[j].trim().startsWith("#"))) j++
                if (j < lines.size) {
                    val url = runCatching { base.resolve(lines[j].trim()).toString() }.getOrNull()
                    if (url != null) {
                        found += HlsVariant(
                            label = label(height, bandwidth, found.size + 1),
                            url = url,
                            height = height,
                            bandwidth = bandwidth,
                        )
                    }
                    i = j
                }
            }
            i++
        }
        return found.sortedByDescending { it.height }
    }

    /** Playlist audio terpisah dari `#EXT-X-MEDIA:TYPE=AUDIO`, kalau ada. */
    fun audioPlaylist(text: String, baseUrl: String): String? {
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return null
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("#EXT-X-MEDIA:")) continue
            val attrs = trimmed.substringAfter(':')
            if (!attrs.contains("TYPE=AUDIO", ignoreCase = true)) continue
            val uri = Regex("URI=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1) ?: continue
            return runCatching { base.resolve(uri).toString() }.getOrNull()
        }
        return null
    }

    private fun label(height: Int, bandwidth: Long, index: Int): String = buildString {
        if (height > 0) append("${height}p")
        if (bandwidth > 0) {
            if (isNotEmpty()) append(" • ")
            val mbps = bandwidth / 1_000_000.0
            append(if (mbps >= 1) String.format("%.1f Mbps", mbps) else "${bandwidth / 1000} kbps")
        }
        if (isEmpty()) append("varian $index")
    }
}
