package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException

class ImageDiagnosticsTest {
    @Test fun detailsExcludeRawMessagesAndPreserveNetworkCause() {
        val t = ImageFailure("OCR", IllegalStateException("Bearer SECRET", SocketTimeoutException("https://private/SECRET")))
        val text = ImageDiagnostics.technical(t)
        assertTrue(text.contains("SocketTimeoutException"))
        assertFalse(text.contains("SECRET"))
        assertFalse(text.contains("https"))
        assertTrue(ImageDiagnostics.technical(ImageIssue(ImageIssue.Kind.HTTP, 429)).startsWith("HTTP 429"))
    }

    @Test fun identifiesInvalidRegionWithoutIncludingText() {
        val raw = """{"regions":[{"bbox":[10,10,200,1100],"original":"SECRET"}]}"""
        val t = runCatching { VisionPage.parse(raw, 800, 800, emptyList()) }.exceptionOrNull()!!
        val details = ImageDiagnostics.technical(t)
        assertTrue(details.startsWith("BOUNDS 1"))
        assertFalse(details.contains("SECRET"))
    }

    @Test(expected = CancellationException::class) fun cancellationRemainsSilent() {
        ImageFailure.during("test") { throw CancellationException() }
    }
}
