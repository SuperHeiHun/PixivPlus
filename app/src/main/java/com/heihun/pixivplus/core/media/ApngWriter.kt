package com.heihun.pixivplus.core.media

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

/** Full-frame RGBA APNG, lossless, source blend, infinite loop, original millisecond delays. */
internal class ApngWriter(output: OutputStream, private val width: Int, private val height: Int,
    private val frames: Int) : AnimationWriter {
    private val out = DataOutputStream(output)
    private var sequence = 0
    private var written = 0
    private var finished = false
    init {
        require(width > 0 && height > 0 && width.toLong() * height <= 4_000_000 && frames > 0)
        out.write(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
        chunk("IHDR", data { writeInt(width); writeInt(height); write(byteArrayOf(8, 6, 0, 0, 0)) })
        chunk("sRGB", byteArrayOf(0))
        chunk("acTL", data { writeInt(frames); writeInt(0) })
    }

    override fun addFrame(rgb: IntArray, delayMs: Int) {
        check(!finished && written < frames)
        require(rgb.size == width * height && delayMs in 1..655350)
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { zip ->
            val row = ByteArray(1 + width * 4)
            for (y in 0 until height) {
                com.heihun.pixivplus.core.task.TaskExecution.check()
                for (x in 0 until width) {
                    val color = rgb[y * width + x]
                    val offset = 1 + x * 4
                    row[offset] = (color ushr 16).toByte()
                    row[offset + 1] = (color ushr 8).toByte()
                    row[offset + 2] = color.toByte()
                    row[offset + 3] = (color ushr 24).toByte()
                }
                zip.write(row)
            }
        }
        val bytes = compressed.toByteArray()
        var remaining = delayMs
        while (remaining > 0) {
            check(written < frames)
            val delay = minOf(remaining, 65535)
            fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
            val divisor = gcd(delay, 1000)
            chunk("fcTL", data {
                writeInt(sequence++); writeInt(width); writeInt(height); writeInt(0); writeInt(0)
                writeShort(delay / divisor); writeShort(1000 / divisor); writeByte(0); writeByte(0)
            })
            var start = 0
            while (start < bytes.size) {
                com.heihun.pixivplus.core.task.TaskExecution.check()
                val end = minOf(start + 65536, bytes.size)
                if (written == 0) chunk("IDAT", bytes.copyOfRange(start, end))
                else chunk("fdAT", data { writeInt(sequence++); write(bytes, start, end - start) })
                start = end
            }
            remaining -= delay
            written++
        }
    }

    override fun finish() {
        check(!finished && written == frames)
        chunk("IEND", byteArrayOf())
        out.flush()
        finished = true
    }

    private fun data(block: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().let { bytes ->
        DataOutputStream(bytes).use(block)
        bytes.toByteArray()
    }
    private fun chunk(name: String, bytes: ByteArray) {
        val type = name.toByteArray(Charsets.US_ASCII)
        out.writeInt(bytes.size); out.write(type); out.write(bytes)
        val crc = CRC32().apply { update(type); update(bytes) }
        out.writeInt(crc.value.toInt())
    }
}
