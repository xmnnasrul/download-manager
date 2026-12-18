package com.down.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsVariantsTest {

    @Test
    fun parsesAndSortsMasterPlaylist() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            high/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720
            https://cdn.example.com/mid.m3u8
        """.trimIndent()
        val variants = HlsVariants.parse(text, "https://example.com/hls/master.m3u8")
        assertEquals(3, variants.size)
        assertEquals(1080, variants[0].height)
        assertEquals("https://example.com/hls/high/index.m3u8", variants[0].url)
        assertEquals(720, variants[1].height)
        assertEquals("https://cdn.example.com/mid.m3u8", variants[1].url)
        assertEquals(360, variants[2].height)
        assertTrue(variants[0].label.startsWith("1080p"))
    }

    @Test
    fun mediaPlaylistHasNoVariants() {
        val text = "#EXTM3U\n#EXTINF:4,\nseg0.ts\n#EXTINF:4,\nseg1.ts\n"
        assertTrue(HlsVariants.parse(text, "https://x/y.m3u8").isEmpty())
    }

    @Test
    fun findsSeparateAudioPlaylist() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=100000
            v/index.m3u8
        """.trimIndent()
        assertEquals(
            "https://x/audio/en.m3u8",
            HlsVariants.audioPlaylist(text, "https://x/master.m3u8"),
        )
    }

    @Test
    fun noAudioPlaylistWhenMuxed() {
        val text = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100000\nv.m3u8\n"
        assertNull(HlsVariants.audioPlaylist(text, "https://x/master.m3u8"))
    }

    @Test
    fun skipsCommentLinesBetweenStreamInfAndUrl() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=100000
            # komentar
            a/index.m3u8
        """.trimIndent()
        val variants = HlsVariants.parse(text, "https://x/master.m3u8")
        assertEquals(1, variants.size)
        assertEquals("https://x/a/index.m3u8", variants[0].url)
    }
}
