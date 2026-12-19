package com.heihun.pixivplus.core.util

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FeatureMenuIdsTest {
    @Test fun `feature menu IDs never collide across independent hooks`() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val ids = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { file ->
            Regex("const val (\\w+) = (0x00f[0-9a-fA-F]{5})").findAll(file.readText()).map {
                Triple(it.groupValues[2].lowercase(), file.name, it.groupValues[1])
            }
        }.toList()
        assertTrue(ids.isNotEmpty())
        assertEquals("Menu IDs: $ids", ids.size, ids.map { it.first }.distinct().size)
        assertTrue(ids.any { it.second == "NetworkReconnectFeature.kt" && it.third == "ID_RECONNECT" })
        assertTrue(ids.any { it.second == "CopyIdFeature.kt" && it.third == "ID_COPY_ID" })
    }
}
