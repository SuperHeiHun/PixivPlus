package com.heihun.pixivplus.core.net

import org.junit.Assert.*
import org.junit.Test

class DetailFilterPolicyTest {
    private fun next(items: List<Boolean>, selected: Int, direction: Int) =
        DetailFilterPolicy.nextVisible(items.size, selected, direction) { items[it] }

    @Test fun forwardSwipeSkipsConsecutiveBlockedWorks() {
        assertEquals(3, next(listOf(false, true, true, false), 1, 1))
    }
    @Test fun backwardSwipeSkipsConsecutiveBlockedWorks() {
        assertEquals(0, next(listOf(false, true, true, false), 2, -1))
    }
    @Test fun visibleSelectionDoesNotJump() {
        assertNull(next(listOf(false, true, false), 0, 1))
        assertNull(next(listOf(false, true, false), 2, -1))
    }
    @Test fun blockedEndReturnsToNearestVisibleWorkWithoutWrapping() {
        assertEquals(0, next(listOf(false, true, true), 2, 1))
        assertEquals(2, next(listOf(true, true, false), 0, -1))
    }
    @Test fun allBlockedOrSingleBlockedWorkStaysMasked() {
        assertNull(next(listOf(true, true, true), 1, 1))
        assertNull(next(listOf(true), 0, -1))
        assertNull(next(emptyList(), 0, 1))
    }
    @Test fun invalidSkipIndexAndDirectionAreRejected() {
        assertNull(next(listOf(true, false), -1, 1))
        assertNull(next(listOf(true, false), 2, -1))
        assertNull(next(listOf(true, false), 0, 0))
        assertNull(next(listOf(true, false), 0, 2))
    }
    @Test fun skipUsesTheSameKeywordTagAndAuthorRules() {
        val works = listOf(FilterWork(1, authorId = 123), FilterWork(2, title = "blocked"),
            FilterWork(3, tags = listOf("blocked" to null)), FilterWork(4, authorId = 456))
        val rules = rules(authors = listOf("123"), keywords = listOf("blocked"), tags = listOf("blocked"))
        assertEquals(3, DetailFilterPolicy.nextVisible(works.size, 0, 1) { works[it].matches(rules) })
        assertEquals(0, DetailFilterPolicy.nextVisible(works.size, 1, -1) { works[it].matches(rules, 123) })
    }
    @Test fun quickBlockRequiresExactEntityNotEqualCopy() {
        val original = FilterWork(1, authorId = 123)
        val copy = original.copy()
        assertTrue(DetailFilterPolicy.containsIdentity(listOf(original), original))
        assertFalse(DetailFilterPolicy.containsIdentity(listOf(copy), original))
        assertFalse(DetailFilterPolicy.containsIdentity(emptyList<Any>(), original))
    }
    @Test fun searchListCanResolveCopiedWorkByExactPixivId() {
        val original = FilterWork(1, authorId = 123)
        val copied = original.copy()
        assertFalse(DetailFilterPolicy.containsIdentity(listOf(copied), original))
        assertTrue(DetailFilterPolicy.containsWorkId(listOf(copied), original.id) { (it as? FilterWork)?.id })
        assertFalse(DetailFilterPolicy.containsWorkId(listOf(copied), 2L) { (it as? FilterWork)?.id })
    }
    @Test fun quickBlockRemovesAllWorksByAuthorAndRetainsOtherAuthors() {
        val items = listOf(FilterWork(1, authorId = 123), FilterWork(2, authorId = 456), FilterWork(3, authorId = 123))
        assertEquals(listOf(2L), items.filterNot { it.matches(rules(authors = listOf("123"))) }.map { it.id })
    }
    @Test fun quickBlockKeepsViewportAtNextSurvivor() {
        assertEquals(0, DetailFilterPolicy.restoreIndex(listOf(1, 2, 3, 4), 0, listOf(2, 4)))
        assertEquals(1, DetailFilterPolicy.restoreIndex(listOf(1, 2, 3, 4), 2, listOf(2, 4)))
    }

    private fun rules(keywords: List<String> = emptyList(), tags: List<String> = emptyList(),
        authors: List<String> = emptyList(), sensitive: Boolean = false) = FilterRules(keywords, tags, authors, sensitive)

    @Test fun authorUidIsExact() {
        assertTrue(FilterWork(1, authorId = 123).matches(rules(authors = listOf("123"))))
        assertFalse(FilterWork(2, authorId = 1234).matches(rules(authors = listOf("123"))))
        assertFalse(FilterWork(3, authorName = "作者123").matches(rules(authors = listOf("123"))))
    }
    @Test fun legacyAuthorNameAndAccountStillMatch() {
        assertTrue(FilterWork(1, authorName = "Some Artist").matches(rules(authors = listOf("artist"))))
        assertTrue(FilterWork(1, authorAccount = "artist-account").matches(rules(authors = listOf("artist"))))
    }
    @Test fun titleRuleRetainsKeywordContainsSemantics() {
        val rule = rules(keywords = listOf("Summer"))
        assertTrue(FilterWork(1, title = "Summer afternoon").matches(rule))
        assertTrue(FilterWork(1, caption = "Summer afternoon").matches(rule))
        assertTrue(FilterWork(1, description = "Summer afternoon").matches(rule))
        assertFalse(FilterWork(1, title = "Winter").matches(rule))
    }
    @Test fun tagOriginalAndTranslationBothMatch() {
        val work = FilterWork(1, tags = listOf("夏" to "Summer"))
        assertTrue(work.matches(rules(tags = listOf("夏"))))
        assertTrue(work.matches(rules(tags = listOf("summer"))))
        assertFalse(work.matches(rules(tags = listOf("winter"))))
    }
    @Test fun caseSensitiveSettingIsShared() {
        val work = FilterWork(1, title = "Summer", tags = listOf("TAG" to null))
        assertFalse(work.matches(rules(keywords = listOf("summer"), sensitive = true)))
        assertFalse(work.matches(rules(tags = listOf("tag"), sensitive = true)))
        assertTrue(work.matches(rules(tags = listOf("tag"))))
    }
    @Test fun adjacentWorksHaveIndependentMasks() {
        val rule = rules(authors = listOf("123"))
        val pages = listOf(FilterWork(1, authorId = 123), FilterWork(2, authorId = 456), FilterWork(3, authorId = 123))
        assertEquals(listOf(true, false, true), pages.map { it.matches(rule) })
    }
    @Test fun disablingOrRemovingRulesUnmasks() {
        val work = FilterWork(1, authorId = 123)
        assertTrue(work.matches(rules(authors = listOf("123"))))
        assertFalse(work.matches(FilterRules.EMPTY))
        assertFalse(work.matches(rules(authors = listOf("456"))))
    }
    @Test fun previewOnlyExemptsExactAuthor() {
        val rule = rules(authors = listOf("123", "456"))
        assertFalse(FilterWork(1, authorId = 123).matches(rule, 123))
        assertTrue(FilterWork(2, authorId = 456).matches(rule, 123))
    }
    @Test fun previewNeverExemptsTagsOrKeywords() {
        assertTrue(FilterWork(1, authorId = 123, title = "blocked").matches(
            rules(keywords = listOf("blocked"), authors = listOf("123")), 123))
        assertTrue(FilterWork(1, authorId = 123, tags = listOf("blocked" to null)).matches(
            rules(tags = listOf("blocked"), authors = listOf("123")), 123))
    }
    @Test fun minimumMetricsShareTheSameMaskAndPageSkipRules() {
        val threshold = FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100)
        assertTrue(FilterWork(1, totalViews = 99).matches(threshold))
        assertFalse(FilterWork(2, totalViews = 100).matches(threshold))
        assertFalse(FilterWork(3).matches(threshold))
    }
    @Test fun missingFieldsDoNotGuessIdentity() {
        assertFalse(FilterWork(1).matches(rules(authors = listOf("123"), tags = listOf("tag"), keywords = listOf("title"))))
    }
    @Test fun restoreStableWorkNotOldNumericPosition() {
        assertEquals(1, DetailFilterPolicy.restoreIndex(listOf(10, 20, 30, 40), 2, listOf(20, 30, 40)))
    }
    @Test fun removedAnchorUsesNextSurvivor() {
        assertEquals(1, DetailFilterPolicy.restoreIndex(listOf(10, 20, 30, 40), 1, listOf(10, 40)))
    }
    @Test fun removedTailUsesPreviousSurvivor() {
        assertEquals(0, DetailFilterPolicy.restoreIndex(listOf(10, 20, 30), 2, listOf(10)))
    }
    @Test fun insertedItemsUseRenderedPositions() {
        assertEquals(3, DetailFilterPolicy.restoreIndex(listOf(0, 10, 20, 0, 30), 2, listOf(0, 10, 0, 30)))
    }
    @Test fun noSurvivingWorkDoesNotScrollToHeader() {
        assertNull(DetailFilterPolicy.restoreIndex(listOf(0, 10, 20), 1, emptyList()))
        assertNull(DetailFilterPolicy.restoreIndex(listOf(0, 10, 20), 1, listOf(0)))
        assertNull(DetailFilterPolicy.restoreIndex(listOf(10, 20), 1, listOf(30)))
    }
    @Test fun invalidAnchorIsRejected() {
        assertNull(DetailFilterPolicy.restoreIndex(emptyList(), 0, listOf(10)))
        assertNull(DetailFilterPolicy.restoreIndex(listOf(10), -1, listOf(10)))
        assertNull(DetailFilterPolicy.restoreIndex(listOf(10), 1, listOf(10)))
    }
}
