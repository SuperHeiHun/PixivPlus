package com.heihun.pixivplus.ui.panel

import org.junit.Assert.*
import org.junit.Test

class DialogActionPolicyTest {
    @Test fun threeButtonsUseTheirNaturalWidthsInsteadOfEqualThirds() {
        assertFalse(DialogActionPolicy.stacked(280, listOf(104, 76, 76), 8))
    }

    @Test fun narrowWidthOrLargerFontsStackWithoutClippingLabels() {
        assertTrue(DialogActionPolicy.stacked(240, listOf(104, 76, 76), 8))
        assertTrue(DialogActionPolicy.stacked(280, listOf(160, 104, 104), 8))
    }

    @Test fun longerTranslationsAlsoStackWithOnlyTwoActions() {
        assertTrue(DialogActionPolicy.stacked(280, listOf(200, 160), 8))
        assertFalse(DialogActionPolicy.stacked(280, listOf(76, 76), 8))
    }

    @Test fun exactFitIncludesOnlyGapsBetweenVisibleButtons() {
        assertFalse(DialogActionPolicy.stacked(272, listOf(104, 76, 76), 8))
        assertTrue(DialogActionPolicy.stacked(271, listOf(104, 76, 76), 8))
        assertFalse(DialogActionPolicy.stacked(104, listOf(104), 8))
        assertFalse(DialogActionPolicy.stacked(0, emptyList(), 8))
    }

    @Test fun layoutCanReturnToRowAfterWindowWidens() {
        val widths = listOf(104, 76, 76)
        assertTrue(DialogActionPolicy.stacked(200, widths, 8))
        assertFalse(DialogActionPolicy.stacked(400, widths, 8))
        assertTrue(DialogActionPolicy.stacked(200, widths, 8))
    }
}
