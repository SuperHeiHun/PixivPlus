package com.heihun.pixivplus.core.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File

/** Platform AVC encoder, 60fps sampling of cumulative frame timings. No audio, white alpha matte. */
internal class Mp4Writer(file: File, private val sourceWidth: Int, private val sourceHeight: Int) : AnimationWriter {
    private val width = (sourceWidth + 1) / 2 * 2
    private val height = (sourceHeight + 1) / 2 * 2
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var started = false
    private var closed = false
    private var samples = 0L
    private var elapsedUs = 0L
    private val info = MediaCodec.BufferInfo()

    init {
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, (width.toLong() * height * 8).coerceIn(2_000_000, 40_000_000).toInt())
                setInteger(MediaFormat.KEY_FRAME_RATE, 60)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            codec.start()
        } catch (t: Throwable) { close(); throw t }
    }

    override fun addFrame(rgb: IntArray, delayMs: Int) {
        require(rgb.size == sourceWidth * sourceHeight && delayMs in 1..655350)
        elapsedUs += delayMs * 1000L
        require(elapsedUs <= 30L * 60 * 1_000_000) { "MP4 duration exceeds 30 minutes" }
        while (samples * 1_000_000 / 60 < elapsedUs) {
            TaskExecution.check()
            val index = input()
            val image = checkNotNull(codec.getInputImage(index)) { "Encoder does not expose YUV input images" }
            try {
                require(image.planes.size == 3)
                fun color(x: Int, y: Int): Int = rgb[minOf(y, sourceHeight - 1) * sourceWidth + minOf(x, sourceWidth - 1)]
                fun component(c: Int, shift: Int): Int {
                    val alpha = c ushr 24
                    return ((c ushr shift and 255) * alpha + 255 * (255 - alpha) + 127) / 255
                }
                for (p in 0..2) {
                    val plane = image.planes[p]
                    val buffer = plane.buffer
                    val base = buffer.position()
                    val scale = if (p == 0) 1 else 2
                    for (y in 0 until height / scale) {
                        TaskExecution.check()
                        for (x in 0 until width / scale) {
                            var r = 0; var g = 0; var b = 0
                            for (dy in 0 until scale) for (dx in 0 until scale) {
                                val c = color(x * scale + dx, y * scale + dy)
                                r += component(c, 16); g += component(c, 8); b += component(c, 0)
                            }
                            r /= scale * scale; g /= scale * scale; b /= scale * scale
                            val value = when (p) {
                                0 -> ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                                1 -> ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                                else -> ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                            }
                            buffer.put(base + y * plane.rowStride + x * plane.pixelStride, value.coerceIn(0, 255).toByte())
                        }
                    }
                }
            } finally { image.close() }
            codec.queueInputBuffer(index, 0, width * height * 3 / 2, samples * 1_000_000 / 60, 0)
            samples++
            drain(false)
        }
    }

    private fun input(): Int {
        val deadline = android.os.SystemClock.elapsedRealtime() + 15_000
        while (true) {
            TaskExecution.check()
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) return index
            drain(false)
            check(android.os.SystemClock.elapsedRealtime() < deadline) { "MP4 encoder input timed out" }
        }
    }

    private fun drain(eos: Boolean) {
        var deadline = android.os.SystemClock.elapsedRealtime() + 15_000
        while (true) {
            TaskExecution.check()
            val index = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(!started)
                    track = checkNotNull(muxer).addTrack(codec.outputFormat)
                    checkNotNull(muxer).start()
                    started = true
                }
                index >= 0 -> {
                    try {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            check(started)
                            val buffer = checkNotNull(codec.getOutputBuffer(index))
                            buffer.position(info.offset); buffer.limit(info.offset + info.size)
                            checkNotNull(muxer).writeSampleData(track, buffer, info)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    } finally { codec.releaseOutputBuffer(index, false) }
                    deadline = android.os.SystemClock.elapsedRealtime() + 15_000
                }
                !eos -> return
                else -> check(android.os.SystemClock.elapsedRealtime() < deadline) { "MP4 encoder output timed out" }
            }
        }
    }

    override fun finish() {
        val index = input()
        codec.queueInputBuffer(index, 0, 0, samples * 1_000_000 / 60, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
        check(started && samples > 0)
        checkNotNull(muxer).stop()
        started = false
    }

    override fun close() {
        if (closed) return
        closed = true
        try { codec.stop() } catch (_: Exception) { }
        try { codec.release() } finally { muxer?.release(); muxer = null }
    }
}
