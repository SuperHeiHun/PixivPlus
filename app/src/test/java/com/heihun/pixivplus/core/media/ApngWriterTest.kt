package com.heihun.pixivplus.core.media

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream

class ApngWriterTest {
    @Test fun `apng preserves rgba timing sequence and looping with valid chunks`() {
        val bytes = ByteArrayOutputStream()
        ApngWriter(bytes, 2, 1, 2).apply {
            addFrame(intArrayOf(0xffffe0bd.toInt(), 0x40808080), 60)
            addFrame(intArrayOf(0xff123456.toInt(), 0x00000000), 125)
            finish()
        }
        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        assertArrayEquals(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10), ByteArray(8).also { input.readFully(it) })
        val chunks = mutableListOf<Pair<String, ByteArray>>()
        while (input.available() > 0) {
            val size = input.readInt()
            val type = ByteArray(4).also { input.readFully(it) }
            val data = ByteArray(size).also { input.readFully(it) }
            assertEquals(CRC32().apply { update(type); update(data) }.value.toInt(), input.readInt())
            chunks.add(String(type, Charsets.US_ASCII) to data)
        }
        assertEquals(listOf("IHDR", "sRGB", "acTL", "fcTL", "IDAT", "fcTL", "fdAT", "IEND"), chunks.map { it.first })
        val control = DataInputStream(ByteArrayInputStream(chunks[2].second))
        assertEquals(2, control.readInt()); assertEquals(0, control.readInt())
        chunks.filter { it.first == "fcTL" }.forEachIndexed { index, chunk ->
            val c = DataInputStream(ByteArrayInputStream(chunk.second))
            assertEquals(index, c.readInt())
            c.skipBytes(16)
            val numerator = c.readUnsignedShort()
            val denominator = c.readUnsignedShort()
            assertEquals(if (index == 0) 60 else 125, numerator * 1000 / denominator)
        }
        val first = InflaterInputStream(ByteArrayInputStream(chunks[4].second)).readBytes()
        assertArrayEquals(byteArrayOf(0, 255.toByte(), 224.toByte(), 189.toByte(), 255.toByte(), 128.toByte(), 128.toByte(), 128.toByte(), 64), first)
        val secondData = chunks[6].second
        assertEquals(2, DataInputStream(ByteArrayInputStream(secondData)).readInt())
        val second = InflaterInputStream(ByteArrayInputStream(secondData.copyOfRange(4, secondData.size))).readBytes()
        assertArrayEquals(byteArrayOf(0, 0x12, 0x34, 0x56, 255.toByte(), 0, 0, 0, 0), second)
    }

    @Test fun `new animation formats roundtrip download history without pages`() {
        for (format in listOf(DownloadFormat.GIF, DownloadFormat.APNG, DownloadFormat.MP4)) {
            val plan = DownloadPlan(123, "animation", OutputPolicy.DEFAULT_FOLDER, format)
            assertEquals(plan, DownloadPlan.decode(plan.encode()))
        }
    }

    @Test fun `long frame delay splits without timing loss`() {
        val bytes = ByteArrayOutputStream()
        ApngWriter(bytes, 1, 1, 2).apply {
            addFrame(intArrayOf(0xff808080.toInt()), 70001)
            finish()
        }
        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        input.skipBytes(8)
        var total = 0
        var controls = 0
        while (input.available() > 0) {
            val size = input.readInt()
            val type = ByteArray(4).also { input.readFully(it) }.toString(Charsets.US_ASCII)
            val data = ByteArray(size).also { input.readFully(it) }
            input.readInt()
            if (type == "fcTL") {
                val frame = DataInputStream(ByteArrayInputStream(data))
                frame.skipBytes(20)
                total += frame.readUnsignedShort() * 1000 / frame.readUnsignedShort()
                controls++
            }
        }
        assertEquals(2, controls)
        assertEquals(70001, total)
    }
}
