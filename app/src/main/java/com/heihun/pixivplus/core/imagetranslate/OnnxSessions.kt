package com.heihun.pixivplus.core.imagetranslate

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File

/** Serial, bounded CPU sessions. A model cannot be removed/replaced during inference. */
internal object OnnxSessions {
    private data class Entry(val stamps: List<Pair<Long, Long>>, val session: OrtSession)
    private val entries = LinkedHashMap<String, Entry>(4, .75f, true)

    fun <T> use(root: File, file: File, verify: () -> Boolean,
                              dependencies: List<File> = listOf(file),
                               block: (OrtEnvironment, OrtSession) -> T): T = synchronized(ModelStorage.lock) {
        synchronized(this) { useLocked(root, file, verify, dependencies, block) }
    }

    private fun <T> useLocked(root: File, file: File, verify: () -> Boolean, dependencies: List<File>,
                              block: (OrtEnvironment, OrtSession) -> T): T {
        TaskExecution.check()
        OcrRuntime.prepare(root, OcrRuntime.onnx)
        val key = file.absolutePath
        var entry = entries[key]
        val stamps = dependencies.map { it.length() to it.lastModified() }
        if (entry != null && stamps != entry.stamps) {
            entries.remove(key)?.session?.close()
            entry = null
        }
        val env = OrtEnvironment.getEnvironment()
        if (entry == null) {
            check(verify())
            while (entries.size >= 2) {
                val oldest = entries.keys.first()
                entries.remove(oldest)?.session?.close()
            }
            val session = OrtSession.SessionOptions().use { options ->
                // Android baseline, not the PC benchmark's 4-thread setting.
                options.setIntraOpNumThreads(2)
                options.setInterOpNumThreads(1)
                options.addConfigEntry("session.intra_op.allow_spinning", "0")
                env.createSession(key, options)
            }
            entry = Entry(stamps, session)
            entries[key] = entry
        }
        return block(env, entry.session).also { TaskExecution.check() }
    }

    @Synchronized fun invalidate(file: File) {
        entries.remove(file.absolutePath)?.session?.close()
    }
}
