package com.heihun.pixivplus.feature.caption

import org.junit.Assert.*
import org.junit.Test

class CaptionRecoveryPolicyTest {
    private val original = "original<br><a href=\"https://example.com/post\">link</a>"
    @Test fun emptyOfficialTranslationFallsBackToOriginalWithLinks() {
        assertFalse(CaptionRecoveryPolicy.protectsTranslation(true, ""))
        assertEquals(original, CaptionRecoveryPolicy.fallback("", original, null))
    }
    @Test fun nonEmptyOfficialTranslationIsNeverOverwritten() {
        assertTrue(CaptionRecoveryPolicy.protectsTranslation(true, "translated"))
        assertNull(CaptionRecoveryPolicy.fallback("translated", original, "cache"))
    }
    @Test fun whitespaceTranslationIsNotContent() {
        assertFalse(CaptionRecoveryPolicy.protectsTranslation(true, " \n\t"))
        assertEquals(original, CaptionRecoveryPolicy.fallback(" \n\t", original, null))
    }
    @Test fun missingOriginalCanUseRecoveredCache() {
        assertEquals(original, CaptionRecoveryPolicy.fallback("", null, original))
        assertEquals(original, CaptionRecoveryPolicy.fallback("", "", original))
    }
    @Test fun actualOriginalPreferredOverOtherCache() {
        assertEquals(original, CaptionRecoveryPolicy.fallback("", original, "other"))
    }
    @Test fun missingAllSourcesRemainsMissing() { assertNull(CaptionRecoveryPolicy.fallback("", null, null)) }
    @Test fun blankSourcesAreNotRendered() { assertNull(CaptionRecoveryPolicy.fallback("", " \n", "\t")) }
    @Test fun originalModeIsNotProtectedAsTranslation() {
        assertFalse(CaptionRecoveryPolicy.protectsTranslation(false, original))
        assertNull(CaptionRecoveryPolicy.fallback(original, original, null))
    }
    @Test fun rebindThenEmptyTranslationCanRecoverAgain() {
        repeat(3) { assertEquals(original, CaptionRecoveryPolicy.fallback("", original, null)) }
    }
    @Test fun lateNativeTranslationStillWinsAfterOriginalFallback() {
        val fallback = CaptionRecoveryPolicy.fallback("", original, null)
        assertEquals(original, fallback)
        assertTrue(CaptionRecoveryPolicy.protectsTranslation(true, "late translated text"))
        assertNull(CaptionRecoveryPolicy.fallback("late translated text", original, null))
    }
}
