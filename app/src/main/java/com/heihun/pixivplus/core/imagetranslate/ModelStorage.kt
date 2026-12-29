package com.heihun.pixivplus.core.imagetranslate

import java.io.File

/** Includes installed packs and interrupted downloads; never deletes user models. */
internal object ModelStorage {
    const val LIMIT = 200L * 1024 * 1024
    val lock = Any()
    fun used(root: File): Long = if (root.exists()) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0
    fun fits(root: File, part: File, bytes: Long) = bytes >= 0 && used(root) - part.length() <= LIMIT - bytes
    fun requireSpace(root: File, part: File, bytes: Long) {
        check(fits(root, part, bytes)) { "OCR_MODEL_STORAGE_LIMIT" }
    }
}
