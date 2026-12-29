package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OcrRuntimeTest {
    @get:Rule val temp = TemporaryFolder()
    private val abi = "arm64-v8a"
    private val entry = "jni/$abi/libexample.so"
    private fun hash(bytes: ByteArray) = RuntimeArchive.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> entries.forEach { (name, data) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
        } }
    }.toByteArray()
    private fun pack(data: ByteArray, native: ByteArray = byteArrayOf(1, 2, 3)) = RuntimeArchive(
        "test-1", "https://example.invalid/test.aar", data.size.toLong(), hash(data),
        mapOf(abi to listOf(RuntimeFile(entry, native.size.toLong(), hash(native)))))

    @Test fun extractsOnlyPinnedAbiAndNeverInstallsDexOrOtherArchitectures() {
        val data = zip(entry to byteArrayOf(1, 2, 3), "jni/x86/libexample.so" to byteArrayOf(4), "classes.jar" to byteArrayOf(5))
        val pack = pack(data)
        val root = temp.newFolder()
        pack.install(root, abi, ByteArrayInputStream(data)) {}
        assertTrue(pack.ready(root, abi))
        val dir = pack.directory(root, abi)
        assertEquals(setOf(".complete", "libexample.so"), dir.list()!!.toSet())
        assertArrayEquals(byteArrayOf(1, 2, 3), dir.resolve("libexample.so").readBytes())
        assertFalse(pack.ready(root, "x86"))
        pack.remove(root, abi)
        assertFalse(pack.ready(root, abi))
    }

    @Test fun archiveAndEntryDigestFailuresKeepOldInstallationAndCleanStage() {
        val data = zip(entry to byteArrayOf(1, 2, 3))
        val pack = pack(data)
        val root = temp.newFolder()
        pack.install(root, abi, ByteArrayInputStream(data)) {}
        for (bad in listOf(pack.copy(sha256 = "0".repeat(64)), pack.copy(files = mapOf(abi to listOf(
            RuntimeFile(entry, 3, "0".repeat(64))))))) {
            assertTrue(runCatching { bad.install(root, abi, ByteArrayInputStream(data)) {} }.isFailure)
            assertTrue(pack.ready(root, abi))
            assertEquals(listOf("test-1"), pack.directory(root, abi).parentFile!!.list()!!.toList())
        }
    }

    @Test fun missingOversizedTruncatedAndUnsafeArchivesNeverActivate() {
        val root = temp.newFolder()
        val good = zip(entry to byteArrayOf(1, 2, 3))
        val data = listOf(zip("classes.jar" to byteArrayOf(1)), zip(entry to byteArrayOf(1, 2, 3, 4)),
            zip(entry to byteArrayOf(1, 2, 3), "../../escape.so" to byteArrayOf(4)))
        for (bytes in data) {
            assertTrue(runCatching { pack(bytes).install(root, abi, ByteArrayInputStream(bytes)) {} }.isFailure)
            assertFalse(pack(bytes).ready(root, abi))
        }
        assertTrue(runCatching { pack(good).install(root, abi, ByteArrayInputStream(good.copyOf(good.size / 2))) {} }.isFailure)
        assertFalse(root.resolve("escape.so").exists())
    }

    @Test fun cancellationKeepsOldLibraryAndModelsAndRetrySucceeds() {
        val data = zip(entry to byteArrayOf(1, 2, 3))
        val pack = pack(data)
        val root = temp.newFolder()
        val model = root.resolve("user.onnx").apply { writeText("model") }
        pack.install(root, abi, ByteArrayInputStream(data)) {}
        assertTrue(runCatching { pack.install(root, abi, ByteArrayInputStream(data)) { error("cancel") } }.isFailure)
        assertTrue(pack.ready(root, abi))
        assertEquals("model", model.readText())
        pack.install(root, abi, ByteArrayInputStream(data)) {}
        assertTrue(pack.ready(root, abi))
        assertTrue(root.walkTopDown().none { it.name.contains("-stage-") })
    }

    @Test fun sharedBudgetCountsModelsAndStagingWithoutDeletingModels() {
        val root = temp.newFolder()
        val model = root.resolve("user.onnx")
        java.io.RandomAccessFile(model, "rw").use { it.setLength(ModelStorage.LIMIT) }
        val data = zip(entry to byteArrayOf(1, 2, 3))
        val pack = pack(data)
        val failure = runCatching { pack.install(root, abi, ByteArrayInputStream(data)) {} }.exceptionOrNull()
        assertEquals("OCR_MODEL_STORAGE_LIMIT", failure?.message)
        assertEquals(ModelStorage.LIMIT, model.length())
        assertFalse(pack.ready(root, abi))
        assertTrue(root.walkTopDown().none { it.name.contains("-stage-") })
    }

    @Test fun picksProcessBitnessRatherThanAlwaysSelectingDevice64Bit() {
        val supported = listOf("arm64-v8a", "armeabi-v7a")
        assertEquals("arm64-v8a", OcrRuntime.selectAbi("aarch64", true, supported))
        assertEquals("armeabi-v7a", OcrRuntime.selectAbi("aarch64", false, supported))
        assertEquals("x86", OcrRuntime.selectAbi("x86_64", false, listOf("x86_64", "x86")))
        assertNull(OcrRuntime.selectAbi("unknown", true, supported))
        assertNull(OcrRuntime.selectAbi("aarch64", true, listOf("x86_64")))
        assertTrue(OcrRuntime.required(OcrMode.NAR, DetectorMode.NONE).contains(OcrRuntime.onnx))
        assertEquals(listOf(OcrRuntime.tess), OcrRuntime.required(OcrMode.BEST, DetectorMode.NONE))
        assertEquals(2, OcrRuntime.required(OcrMode.BEST_NAR, DetectorMode.D).size)
    }

    @Test fun executableHeaderIdentifiesActualProcessDespiteSpoofedDeviceProperties() {
        val header = ByteArray(20).apply {
            this[0] = 127; this[1] = 69; this[2] = 76; this[3] = 70; this[4] = 2; this[5] = 1; this[18] = 62
        }
        assertEquals("x86_64", OcrRuntime.elfArch(header))
        header[18] = 183.toByte()
        assertEquals("aarch64", OcrRuntime.elfArch(header))
        header[4] = 1
        assertNull(OcrRuntime.elfArch(header))
        header[18] = 40
        assertEquals("arm", OcrRuntime.elfArch(header))
        header[18] = 3
        assertEquals("x86", OcrRuntime.elfArch(header))
        assertNull(OcrRuntime.elfArch(byteArrayOf()))
    }
}
