package com.heihun.pixivplus.feature.history

import org.junit.Assert.*
import org.junit.Test

class HistoryBridgeHostContractTest {
    private val base = "https://app-api.pixiv.net/v1/user/browsing-history/"
    @Test fun knownVersionsOnly() {
        assertTrue(HistoryBridgeHostContract.supports("6.208.0", 71335))
        assertTrue(HistoryBridgeHostContract.supports("6.192.1", 67458))
        assertFalse(HistoryBridgeHostContract.supports("6.208.0", 67458))
        assertFalse(HistoryBridgeHostContract.supports("6.192.1", 71335))
        assertFalse(HistoryBridgeHostContract.supports("unknown", 71335))
    }
    @Test fun exactIllustEndpoint() { assertEquals("illusts", HistoryBridgeHostContract.kind(base + "illusts")) }
    @Test fun exactNovelEndpoint() { assertEquals("novels", HistoryBridgeHostContract.kind(base + "novels")) }
    @Test fun queryAndLocalPaginationAllowed() {
        assertEquals("illusts", HistoryBridgeHostContract.kind(base + "illusts?offset=30&plp_offset=60"))
    }
    @Test fun explicitHttpsPortAllowed() {
        assertEquals("novels", HistoryBridgeHostContract.kind(base.replace(".net/", ".net:443/") + "novels"))
    }
    @Test fun insecureTransportRejected() { assertNull(HistoryBridgeHostContract.kind(base.replace("https:", "http:") + "novels")) }
    @Test fun foreignHostAndUserInfoRejected() {
        for (host in listOf("evil.test", "app-api.pixiv.net.evil.test", "user@app-api.pixiv.net", "app-api.pixiv.net:8443"))
            assertNull(HistoryBridgeHostContract.kind(base.replace("app-api.pixiv.net", host) + "novels"))
    }
    @Test fun substringAndSuffixRejected() {
        for (path in listOf("illusts/extra", "illusts-more", "novels/", "illusts#ignored"))
            assertNull(HistoryBridgeHostContract.kind(base + path))
    }
    @Test fun writeEndpointsRejected() {
        for (kind in listOf("illust", "novel")) assertNull(HistoryBridgeHostContract.kind(
            "https://app-api.pixiv.net/v2/user/browsing-history/$kind/add"))
    }
    @Test fun queryDisguisedAsEndpointRejected() { assertNull(HistoryBridgeHostContract.kind("https://app-api.pixiv.net/other?next=" + base + "novels")) }
    @Test fun encodedOrMalformedPathRejected() {
        for (url in listOf(base + "%6eovels", base + "../novels", "not a url", ""))
            assertNull(HistoryBridgeHostContract.kind(url))
    }
    @Test fun boundedPreviewAndMissingDeclarations() {
        assertEquals(4194304L, HistoryBridgeHostContract.MAX_BODY_BYTES)
        assertFalse(HistoryBridgeHostContract.verify(javaClass.classLoader!!))
    }
}
