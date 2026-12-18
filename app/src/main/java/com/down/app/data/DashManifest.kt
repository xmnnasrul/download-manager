package com.down.app.data

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.URI

enum class DashKind { VIDEO, AUDIO }

/** Satu representasi DASH yang siap diunduh (init + daftar segmen). */
data class DashTrack(
    val kind: DashKind,
    val initUrl: String?,
    val segmentUrls: List<String>,
    val mimeType: String,
    val codecs: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val singleFile: Boolean = false,
)

data class DashManifest(
    val video: DashTrack?,
    val audio: DashTrack?,
    val drmBlocked: Boolean,
    val durationMs: Long,
    /** Semua representasi video, terbaik dulu - buat pemilihan kualitas. */
    val videoOptions: List<DashTrack> = emptyList(),
)

/** Node XML sederhana biar interpretasi MPD gampang dibaca dan dites. */
private class Node(
    val name: String,
    val attrs: Map<String, String>,
) {
    val children = mutableListOf<Node>()
    val text = StringBuilder()

    fun child(name: String): Node? = children.firstOrNull { it.name == name }
    fun all(name: String): List<Node> = children.filter { it.name == name }
    fun attr(name: String): String? = attrs[name]
}

private fun parseTree(parser: XmlPullParser): Node? {
    var event = parser.eventType
    val stack = ArrayDeque<Node>()
    var root: Node? = null
    while (event != XmlPullParser.END_DOCUMENT) {
        when (event) {
            XmlPullParser.START_TAG -> {
                val attrs = (0 until parser.attributeCount).associate {
                    parser.getAttributeName(it) to (parser.getAttributeValue(it) ?: "")
                }
                val node = Node(parser.name, attrs)
                if (stack.isEmpty()) root = node else stack.last().children += node
                stack.addLast(node)
            }
            XmlPullParser.TEXT -> {
                stack.lastOrNull()?.text?.append(parser.text ?: "")
            }
            XmlPullParser.END_TAG -> {
                if (stack.isNotEmpty()) stack.removeLast()
            }
        }
        event = parser.next()
    }
    return root
}

private fun resolve(base: String, rel: String): String {
    if (rel.isBlank()) return base
    return runCatching { URI(base).resolve(rel).toString() }.getOrDefault(rel)
}

/** BaseURL bertingkat: MPD -> Period -> AdaptationSet -> Representation. */
private fun baseChain(node: Node, parents: List<String>, manifestUrl: String): List<String> {
    val result = parents.toMutableList()
    node.all("BaseURL").forEach { base ->
        val raw = base.text.toString().trim()
        if (raw.isNotEmpty()) {
            val parent = result.lastOrNull() ?: manifestUrl
            result += resolve(parent, raw)
        }
    }
    return result
}

/** Durasi ISO 8601 gaya "PT1H2M3.5S" ke milidetik. */
internal fun parseIsoDuration(value: String?): Long {
    if (value.isNullOrBlank()) return 0
    val m = Regex("P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?)?")
        .find(value.trim()) ?: return 0
    val days = m.groupValues[1].toLongOrNull() ?: 0
    val hours = m.groupValues[2].toLongOrNull() ?: 0
    val minutes = m.groupValues[3].toLongOrNull() ?: 0
    val seconds = m.groupValues[4].toDoubleOrNull() ?: 0.0
    return (((days * 24 + hours) * 60 + minutes) * 60) * 1000 + (seconds * 1000).toLong()
}

private val templateToken = Regex("\\$([A-Za-z]+)(%0(\\d+)d)?\\$")

internal fun fillTemplate(
    template: String,
    repId: String,
    bandwidth: Long,
    number: Long,
    time: Long,
): String = templateToken.replace(template) { m ->
    when (m.groupValues[1]) {
        "RepresentationID" -> repId
        "Number" -> {
            val width = m.groupValues[3]
            if (width.isNotEmpty()) "%0${width}d".format(number) else number.toString()
        }
        "Time" -> time.toString()
        "Bandwidth" -> bandwidth.toString()
        else -> m.value
    }
}

private fun isDrm(@Suppress("UNUSED_PARAMETER") node: Node): Boolean {
    // Semua elemen ContentProtection dianggap DRM. App ini nggak pernah mencoba bypass,
    // jadi lebih aman menolak daripada salah mengira konten terenkripsi itu biasa.
    return true
}

private fun timelineOf(template: Node?): List<Pair<Long, Long>> {
    val timeline = template?.child("SegmentTimeline") ?: return emptyList()
    val result = mutableListOf<Pair<Long, Long>>()
    var time = 0L
    timeline.all("S").forEach { s ->
        val t = s.attr("t")?.toLongOrNull()
        if (t != null) time = t
        val d = s.attr("d")?.toLongOrNull() ?: return@forEach
        val repeat = s.attr("r")?.toLongOrNull() ?: 0
        var left = (repeat + 1).coerceAtLeast(1)
        while (left > 0) {
            result += time to d
            time += d
            left--
        }
    }
    return result
}

fun parseDashManifest(xml: String, manifestUrl: String): DashManifest {
    val factory = XmlPullParserFactory.newInstance()
    factory.isNamespaceAware = false
    val parser = factory.newPullParser().apply { setInput(xml.reader()) }
    return parseDashManifest(parser, manifestUrl)
}

/** Entry point yang bisa dites dengan parser XML apa pun (di unit test: KXmlParser). */
internal fun parseDashManifest(parser: XmlPullParser, manifestUrl: String): DashManifest {
    val root = parseTree(parser) ?: return DashManifest(null, null, false, 0)
    val mpdDuration = parseIsoDuration(root.attr("mediaPresentationDuration"))
    val mpdBases = baseChain(root, emptyList(), manifestUrl)

    val videos = mutableListOf<DashTrack>()
    val audios = mutableListOf<DashTrack>()
    var sawDrm = false

    root.all("Period").forEach { period ->
        val periodBases = baseChain(period, mpdBases, manifestUrl)
        val periodDuration = parseIsoDuration(period.attr("duration")).takeIf { it > 0 }
            ?: mpdDuration

        period.all("AdaptationSet").forEach { adaptation ->
            val adaptationBases = baseChain(adaptation, periodBases, manifestUrl)
            val drm = adaptation.all("ContentProtection").any { isDrm(it) }
            if (drm) sawDrm = true
            val adaptationTemplate = adaptation.child("SegmentTemplate")
            val adaptationList = adaptation.child("SegmentList")

            adaptation.all("Representation").forEach { rep ->
                if (drm) return@forEach
                val repBases = baseChain(rep, adaptationBases, manifestUrl)
                val template = rep.child("SegmentTemplate") ?: adaptationTemplate
                val segmentList = rep.child("SegmentList") ?: adaptationList
                val segmentBase = rep.child("SegmentBase") ?: adaptation.child("SegmentBase")

                val mime = rep.attr("mimeType") ?: adaptation.attr("mimeType") ?: ""
                val contentType = adaptation.attr("contentType") ?: mime.substringBefore('/')
                val kind = when {
                    contentType.startsWith("video") || mime.startsWith("video") -> DashKind.VIDEO
                    contentType.startsWith("audio") || mime.startsWith("audio") -> DashKind.AUDIO
                    else -> return@forEach
                }
                val repId = rep.attr("id") ?: ""
                val bandwidth = rep.attr("bandwidth")?.toLongOrNull() ?: 0
                val base = repBases.lastOrNull() ?: manifestUrl
                val codecs = rep.attr("codecs") ?: adaptation.attr("codecs") ?: ""

                val initUrl: String?
                val segments: List<String>
                var singleFile = false
                if (template != null) {
                    val timescale = template.attr("timescale")?.toLongOrNull() ?: 1L
                    val startNumber = template.attr("startNumber")?.toLongOrNull() ?: 1L
                    val duration = template.attr("duration")?.toLongOrNull() ?: 0L
                    val timeline = timelineOf(template)
                    val mediaTpl = template.attr("media") ?: ""
                    val initTpl = template.attr("initialization")
                    initUrl = initTpl?.let {
                        resolve(base, fillTemplate(it, repId, bandwidth, startNumber, 0))
                    }
                    segments = if (timeline.isNotEmpty()) {
                        timeline.mapIndexed { i, (t, _) ->
                            resolve(
                                base,
                                fillTemplate(mediaTpl, repId, bandwidth, startNumber + i, t),
                            )
                        }
                    } else if (duration > 0 && periodDuration > 0) {
                        val count = ((periodDuration * timescale / 1000.0) / duration).toLong()
                            .let { if (it * duration * 1000 < periodDuration * timescale) it + 1 else it }
                            .coerceAtLeast(1)
                        (0 until count).map { i ->
                            val number = startNumber + i
                            resolve(
                                base,
                                fillTemplate(mediaTpl, repId, bandwidth, number, i * duration),
                            )
                        }
                    } else {
                        emptyList()
                    }
                } else if (segmentList != null) {
                    val init = segmentList.child("Initialization")?.attr("sourceURL")
                    initUrl = init?.let { resolve(base, it) }
                    segments = segmentList.all("SegmentURL").mapNotNull { s ->
                        s.attr("media")?.let { resolve(base, it) }
                    }
                } else if (segmentBase != null ||
                    (repBases.isNotEmpty() &&
                        base.substringBefore('?').substringAfterLast('/').contains('.'))
                ) {
                    // File tunggal: init + index ada di dalam file yang sama.
                    singleFile = true
                    initUrl = null
                    segments = listOf(base)
                } else {
                    return@forEach
                }
                if (segments.isEmpty()) return@forEach

                val track = DashTrack(
                    kind = kind,
                    initUrl = initUrl,
                    segmentUrls = segments,
                    mimeType = mime.ifBlank { if (kind == DashKind.VIDEO) "video/mp4" else "audio/mp4" },
                    codecs = codecs,
                    bandwidth = bandwidth,
                    width = rep.attr("width")?.toIntOrNull() ?: 0,
                    height = rep.attr("height")?.toIntOrNull() ?: 0,
                    singleFile = singleFile,
                )
                if (kind == DashKind.VIDEO) videos += track else audios += track
            }
        }
    }

    val videoOptions = videos.sortedWith(
        compareByDescending<DashTrack> { it.height }.thenByDescending { it.bandwidth },
    )
    return DashManifest(
        video = videoOptions.firstOrNull(),
        audio = audios.maxByOrNull { it.bandwidth },
        drmBlocked = sawDrm && videos.isEmpty() && audios.isEmpty(),
        durationMs = mpdDuration,
        videoOptions = videoOptions,
    )
}
