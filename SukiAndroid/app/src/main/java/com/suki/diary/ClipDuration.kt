package com.suki.diary

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val SukiLogDurationMillis = 3_000L
private const val SukiLogDurationUs = SukiLogDurationMillis * 1_000

internal suspend fun setSukiLogDuration(file: File) = withContext(Dispatchers.IO) {
    val exact = File.createTempFile("sukilog-duration-", ".mp4", file.parentFile)
    try {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val muxer = MediaMuxer(exact.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val tracks = mutableMapOf<Int, Int>()
                var bufferSize = 128 * 1024
                for (index in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(index)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                            muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
                        }
                        bufferSize = maxOf(
                            bufferSize, format.getInteger(MediaFormat.KEY_WIDTH) * format.getInteger(MediaFormat.KEY_HEIGHT) * 2,
                        )
                    } else if (!mime.startsWith("audio/")) {
                        continue
                    }
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        bufferSize = maxOf(bufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                    tracks[index] = muxer.addTrack(format)
                    extractor.selectTrack(index)
                }
                val startUs = extractor.sampleTime
                if (startUs < 0) throw IOException("录像没有可保存的画面")
                muxer.start()
                val buffer = ByteBuffer.allocateDirect(bufferSize)
                val info = MediaCodec.BufferInfo()
                val written = mutableSetOf<Int>()
                while (extractor.sampleTrackIndex >= 0) {
                    ensureActive()
                    val timeUs = extractor.sampleTime - startUs
                    if (timeUs in 0 until SukiLogDurationUs) {
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                        val track = tracks.getValue(extractor.sampleTrackIndex)
                        info.set(0, size, timeUs, flags)
                        muxer.writeSampleData(track, buffer, info)
                        written.add(track)
                    }
                    extractor.advance()
                }
                // MP4 uses this timestamp as the end of each track's last sample, without re-encoding.
                info.set(0, 0, SukiLogDurationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                buffer.clear()
                written.forEach { muxer.writeSampleData(it, buffer, info) }
                muxer.stop()
            } finally {
                muxer.release()
            }
        } finally {
            extractor.release()
        }
        ensureActive()
        Files.move(exact.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        exact.delete()
    }
    Unit
}
