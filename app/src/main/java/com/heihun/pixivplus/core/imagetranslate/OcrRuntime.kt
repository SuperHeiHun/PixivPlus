package com.heihun.pixivplus.core.imagetranslate

import android.os.Build
import android.os.Process
import java.io.File

/** Fixed, hash-verified native code only. This class never downloads from an inference path. */
object OcrRuntime {
    private var root: File? = null
    private val loaded = mutableSetOf<String>()
    internal val onnx get() = OcrRuntimeCatalog.archives[0]
    internal val tess get() = OcrRuntimeCatalog.archives[1]

    internal fun selectAbi(arch: String, is64Bit: Boolean, supported: List<String>): String? {
        val mapped = when (arch.lowercase()) {
            "aarch64", "arm64", "arm64-v8a" -> if (is64Bit) "arm64-v8a" else "armeabi-v7a"
            "arm", "armv7l", "armeabi-v7a", "armv8l" -> if (is64Bit) "arm64-v8a" else "armeabi-v7a"
            "x86_64", "amd64" -> if (is64Bit) "x86_64" else "x86"
            "x86", "i686", "i386" -> if (is64Bit) "x86_64" else "x86"
            else -> return null
        }
        return mapped.takeIf { it in supported }
    }

    internal fun elfArch(header: ByteArray): String? {
        if (header.size < 20 || header[0] != 127.toByte() || header[1] != 69.toByte() ||
            header[2] != 76.toByte() || header[3] != 70.toByte() || header[5] != 1.toByte()) return null
        val machine = (header[18].toInt() and 255) or ((header[19].toInt() and 255) shl 8)
        return when (machine) {
            183 -> "aarch64".takeIf { header[4] == 2.toByte() }
            40 -> "arm".takeIf { header[4] == 1.toByte() }
            62 -> "x86_64".takeIf { header[4] == 2.toByte() }
            3 -> "x86".takeIf { header[4] == 1.toByte() }
            else -> null
        }
    }

    // Some emulators spoof os.arch and device ABIs. Inspect the executable of this process instead.
    internal fun abi(): String? = runCatching {
        val header = ByteArray(20)
        java.io.DataInputStream(File("/proc/self/exe").inputStream()).use { it.readFully(header) }
        val arch = elfArch(header) ?: return null
        selectAbi(arch, Process.is64Bit(), Build.SUPPORTED_ABIS.toList())
    }.getOrNull()
    internal fun required(mode: OcrMode, detector: DetectorMode): List<RuntimeArchive> = buildList {
        if (mode.version != null) add(tess)
        if (mode.nar || detector != DetectorMode.NONE) add(onnx)
    }

    internal fun ready(root: File, mode: OcrMode, detector: DetectorMode): Boolean {
        val abi = abi() ?: return false
        return required(mode, detector).all { it.ready(root, abi) }
    }

    @Synchronized internal fun prepare(root: File, vararg archives: RuntimeArchive) {
        val abi = abi() ?: error("OCR_RUNTIME_ABI")
        check(archives.all { it.ready(root, abi) }) { "OCR_RUNTIME_REQUIRED" }
        this.root = root
    }

    /** AGP rewrites only OCR dependency loadLibrary calls to this exact static signature. */
    @JvmStatic @Synchronized fun loadLibrary(name: String) {
        val archive = when (name) {
            "onnxruntime", "onnxruntime4j_jni" -> onnx
            "jpeg", "pngx", "leptonica", "tesseract" -> tess
            else -> error("OCR_RUNTIME_LIBRARY")
        }
        val base = checkNotNull(root) { "OCR_RUNTIME_REQUIRED" }
        val abi = abi() ?: error("OCR_RUNTIME_ABI")
        check(archive.ready(base, abi)) { "OCR_RUNTIME_REQUIRED" }
        if (name == "onnxruntime4j_jni") loadLibrary("onnxruntime")
        val spec = archive.files.getValue(abi).single { it.name == "lib$name.so" }
        val file = File(archive.directory(base, abi), spec.name)
        if (file.absolutePath in loaded) return
        check(file.canonicalFile.parentFile == archive.directory(base, abi).canonicalFile &&
            file.length() == spec.bytes && RuntimeArchive.hash(file) == spec.sha256) { "OCR_RUNTIME_INTEGRITY" }
        System.load(file.absolutePath)
        loaded += file.absolutePath
    }
}
