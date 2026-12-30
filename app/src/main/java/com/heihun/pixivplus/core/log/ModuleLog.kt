package com.heihun.pixivplus.core.log

import android.util.Log
import java.util.ArrayDeque

object ModuleLog {

    const val TAG = "PixivPlus"
    private const val CAPACITY = 2000
    private val buffer = ArrayDeque<String>(CAPACITY)
    private val scopedSink = ThreadLocal<((String, String) -> Unit)?>()

    /** Capture only synchronous logs in this lifecycle call, not unrelated worker threads. */
    internal fun <T> capture(sink: (String, String) -> Unit, block: () -> T): T {
        val previous = scopedSink.get()
        scopedSink.set(sink)
        return try { block() } finally {
            if (previous == null) scopedSink.remove() else scopedSink.set(previous)
        }
    }

    fun d(tag: String, message: String) = append("D", tag, message, null)

    fun i(tag: String, message: String) = append("I", tag, message, null)

    fun w(tag: String, message: String, error: Throwable? = null) = append("W", tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = append("E", tag, message, error)

    fun dump(): List<String> = synchronized(buffer) { buffer.toList() }

    fun clear() = synchronized(buffer) { buffer.clear() }

    private fun append(level: String, tag: String, message: String, error: Throwable?) {
        try { com.heihun.pixivplus.feature.HookDiagnostics.observe(level, tag, message, error) } catch (_: Throwable) { }
        val line = buildString {
            append(System.currentTimeMillis())
            append(' ')
            append(level)
            append('/')
            append(tag)
            append(": ")
            append(message)
            if (error != null) {
                append('\n')
                append(Log.getStackTraceString(error))
            }
        }
        synchronized(buffer) {
            while (buffer.size >= CAPACITY) buffer.pollFirst()
            buffer.addLast(line)
        }
        try { scopedSink.get()?.invoke(level, line) } catch (_: Throwable) { }
        try {
            when (level) {
                "E" -> Log.e(TAG, "PLP: $tag: $message", error)
                "W" -> Log.w(TAG, "PLP: $tag: $message", error)
                else -> Log.d(TAG, "PLP: $tag: $message")
            }
        } catch (_: Throwable) {
        }
    }
}
