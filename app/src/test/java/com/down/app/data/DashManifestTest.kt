package com.down.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser

class DashManifestTest {

    private fun parse(
        xml: String,
        url: String = "https://cdn.example.com/video/manifest.mpd",
    ): DashManifest = parseDashManifest(KXmlParser().apply { setInput(xml.reader()) }, url)

    @Test
    fun picksHighestVideoAndAudio() {
        val manifest = parse(
            """
            <MPD mediaPresentationDuration="PT6S">
              <Period duration="PT6S">
                <AdaptationSet mimeType="video/mp4" contentType="video">
                  <SegmentTemplate timescale="1000" duration="2000" startNumber="1"
                    media="v/${'$'}RepresentationID${'$'}/${'$'}Number${'$'}.m4s"
                    initialization="v/${'$'}RepresentationID${'$'}/init.mp4"/>
                  <Representation id="v1" bandwidth="500000" width="640" height="360"/>
                  <Representation id="v2" bandwidth="2000000" width="1280" height="720"/>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4" contentType="audio">
                  <SegmentTemplate timescale="1000" duration="2000" media="a/${'$'}RepresentationID${'$'}/${'$'}Number${'$'}.m4s"/>
                  <Representation id="a1" bandwidth="128000"/>
                  <Representation id="a2" bandwidth="192000"/>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        val video = manifest.video!!
        val audio = manifest.audio!!
        assertEquals("https://cdn.example.com/video/v/v2/init.mp4", video.initUrl)
        assertEquals(3, video.segmentUrls.size)
        assertEquals("https://cdn.example.com/video/v/v2/1.m4s", video.segmentUrls.first())
        assertEquals("https://cdn.example.com/video/a/a2/1.m4s", audio.segmentUrls.first())
        assertEquals(6000, manifest.durationMs)
        // Pilihan kualitas: dua representasi video, terbaik dulu.
        assertEquals(listOf(720, 360), manifest.videoOptions.map { it.height })
    }

    @Test
    fun resolvesNestedBaseUrls() {
        val manifest = parse(
            """
            <MPD mediaPresentationDuration="PT4S">
              <BaseURL>https://media.example.com/root/</BaseURL>
              <Period duration="PT4S">
                <BaseURL>period/</BaseURL>
                <AdaptationSet mimeType="video/mp4">
                  <SegmentTemplate duration="2" timescale="1" media="seg-${'$'}Number${'$'}.m4s"/>
                  <Representation id="v" bandwidth="1">
                    <BaseURL>rep/</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        val video = manifest.video!!
        assertEquals(
            listOf(
                "https://media.example.com/root/period/rep/seg-1.m4s",
                "https://media.example.com/root/period/rep/seg-2.m4s",
            ),
            video.segmentUrls,
        )
    }

    @Test
    fun segmentTimelineWithRepeat() {
        val manifest = parse(
            """
            <MPD mediaPresentationDuration="PT1M">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <SegmentTemplate media="s${'$'}Time${'$'}.m4s" timescale="1">
                    <SegmentTimeline>
                      <S t="10" d="5" r="1"/>
                      <S d="4"/>
                    </SegmentTimeline>
                  </SegmentTemplate>
                  <Representation id="v" bandwidth="1"/>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                "https://cdn.example.com/video/s10.m4s",
                "https://cdn.example.com/video/s15.m4s",
                "https://cdn.example.com/video/s20.m4s",
            ),
            manifest.video!!.segmentUrls,
        )
    }

    @Test
    fun segmentListWithInitialization() {
        val manifest = parse(
            """
            <MPD>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v" bandwidth="1">
                    <BaseURL>video/</BaseURL>
                    <SegmentList>
                      <Initialization sourceURL="init.mp4"/>
                      <SegmentURL media="s1.m4s"/>
                      <SegmentURL media="s2.m4s"/>
                    </SegmentList>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        val video = manifest.video!!
        assertEquals("https://cdn.example.com/video/video/init.mp4", video.initUrl)
        assertEquals(
            listOf(
                "https://cdn.example.com/video/video/s1.m4s",
                "https://cdn.example.com/video/video/s2.m4s",
            ),
            video.segmentUrls,
        )
    }

    @Test
    fun singleFileWithSegmentBase() {
        val manifest = parse(
            """
            <MPD>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v" bandwidth="1">
                    <BaseURL>movie.mp4</BaseURL>
                    <SegmentBase indexRange="100-200"/>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        val video = manifest.video!!
        assertTrue(video.singleFile)
        assertEquals(listOf("https://cdn.example.com/video/movie.mp4"), video.segmentUrls)
    }

    @Test
    fun drmOnlyManifestIsBlocked() {
        val manifest = parse(
            """
            <MPD>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <ContentProtection schemeIdUri="urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED"/>
                  <SegmentTemplate duration="2" timescale="1" media="s${'$'}Number${'$'}.m4s"/>
                  <Representation id="v" bandwidth="1"/>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        assertNull(manifest.video)
        assertTrue(manifest.drmBlocked)
    }

    @Test
    fun textAdaptationSetIsIgnored() {
        val manifest = parse(
            """
            <MPD>
              <Period>
                <AdaptationSet mimeType="text/vtt" contentType="text">
                  <Representation id="t" bandwidth="1">
                    <BaseURL>sub.vtt</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )
        assertNull(manifest.video)
        assertNull(manifest.audio)
    }

    @Test
    fun isoDurationAndTemplateFormatting() {
        assertEquals(3723500, parseIsoDuration("PT1H2M3.5S"))
        assertEquals(90000, parseIsoDuration("PT1M30S"))
        assertEquals(0, parseIsoDuration(null))
        assertEquals(
            "v1-00007-100-500",
            fillTemplate(
                "${'$'}RepresentationID${'$'}-${'$'}Number%05d${'$'}-${'$'}Time${'$'}-${'$'}Bandwidth${'$'}",
                "v1",
                500,
                7,
                100,
            ),
        )
    }
}
