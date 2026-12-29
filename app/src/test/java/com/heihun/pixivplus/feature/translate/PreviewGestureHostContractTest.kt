package com.heihun.pixivplus.feature.translate

import org.junit.Assert.*
import org.junit.Test

class PreviewGestureHostContractTest {
    private val mapping = PreviewGestureHostContract(Listener::class.java.name, "h")
    @Test fun exactListenerVersions() {
        assertEquals("q17", PreviewGestureHostContract.forHost("6.192.1", 67458)?.listener)
        assertEquals("zh7", PreviewGestureHostContract.forHost("6.208.0", 71335)?.listener)
    }
    @Test fun unknownAndCrossedVersionsReject() {
        assertNull(PreviewGestureHostContract.forHost("6.208.0", 67458))
        assertNull(PreviewGestureHostContract.forHost("6.192.1", 71335))
        assertNull(PreviewGestureHostContract.forHost("other", 71335))
    }
    @Test fun listenerMustOwnExactImage() {
        val image = Any()
        assertTrue(mapping.owns(Listener(image), image))
        assertFalse(mapping.owns(Listener(Any()), image))
    }
    @Test fun similarListenerIsNotNativeListener() {
        val image = Any()
        assertFalse(mapping.owns(Other(image), image))
    }
    private class Listener(val h: Any)
    private class Other(val h: Any)
}
