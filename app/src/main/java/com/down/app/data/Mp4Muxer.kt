package com.down.app.data

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/** Gabungkan track video/audio dari beberapa file MP4 jadi satu MP4. */
object Mp4Muxer {

    fun mux(inputs: List<File>, dest: File): Boolean {
        val muxer = MediaMuxer(dest.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val sources = mutableListOf<Pair<MediaExtractor, Int>>()
        var started = false
        var success = false
        try {
            for (file in inputs) {
                val extractor = MediaExtractor()
                if (runCatching { extractor.setDataSource(file.absolutePath) }.isFailure) {
                    extractor.release()
                    continue
                }
                var used = false
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                    extractor.selectTrack(i)
                    val muxTrack = runCatching { muxer.addTrack(format) }.getOrNull() ?: continue
                    sources += extractor to muxTrack
                    used = true
                }
                if (!used) extractor.release()
            }
            if (sources.isEmpty()) return false
            muxer.start()
            started = true
            val buffer = ByteBuffer.allocateDirect(4 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var written = 0L
            for ((extractor, muxTrack) in sources) {
                buffer.clear()
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(muxTrack, buffer, info)
                    written += size
                    buffer.clear()
                    if (!extractor.advance()) break
                }
            }
            success = written > 0 && dest.length() > 0
            return success
        } catch (_: Throwable) {
            return false
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            sources.forEach { (extractor, _) -> runCatching { extractor.release() } }
            if (!success) dest.delete()
        }
    }

    /** Ambil track audio saja dari file video/audio, simpan sebagai M4A. */
    fun extractAudio(input: File, dest: File): Boolean {
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(dest.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        var success = false
        try {
            extractor.setDataSource(input.absolutePath)
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                if (mime?.startsWith("audio/") == true) {
                    audioTrack = i
                    break
                }
            }
            if (audioTrack < 0) return false
            extractor.selectTrack(audioTrack)
            val format = extractor.getTrackFormat(audioTrack)
            val muxTrack = muxer.addTrack(format)
            muxer.start()
            started = true
            val buffer = ByteBuffer.allocateDirect(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var written = 0L
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(muxTrack, buffer, info)
                written += size
                buffer.clear()
                if (!extractor.advance()) break
            }
            success = written > 0 && dest.length() > 0
            return success
        } catch (_: Throwable) {
            return false
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { extractor.release() }
            if (!success) dest.delete()
        }
    }

    /** Gabungkan file-file berurutan jadi satu file (mis. segmen fMP4). */
    fun concat(files: List<File>, dest: File): Boolean = runCatching {
        dest.outputStream().use { out ->
            files.forEach { file ->
                if (!file.exists()) return@forEach
                file.inputStream().use { it.copyTo(out) }
            }
        }
        dest.exists() && dest.length() > 0
    }.getOrDefault(false)
}
