package com.smap.core.domain.poi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VietnameseStreetFuzzyMatcherTest {
    @Test
    fun matchesCommonSpeechRecognitionErrors() {
        val cases = mapOf(
            "nguyen xuy" to "nguyen xi",
            "xu van hanh" to "su van hanh",
            "chuong chinh" to "truong chinh",
            "ni su quynh lien" to "ni su huynh lien",
            "luy ban bic" to "luy ban bich"
        )
        val candidates = cases.values.toList() + listOf("le loi", "tran hung dao")
        for ((query, expected) in cases) {
            assertEquals(query, expected, VietnameseStreetFuzzyMatcher.findBestStreetMatch(query, candidates))
        }
    }

    @Test
    fun realWorldAddressKeepsHouseNumberAndMatchesCanonicalStreet() {
        val query = VietnameseAddressParser.parse("142 nguyễn xúy")
        val canonical = VietnameseAddressParser.parse("142 Nguyễn Xí")
        assertEquals("142", query.houseNumber)
        assertEquals(
            canonical.streetQuery,
            VietnameseStreetFuzzyMatcher.findBestStreetMatch(query.streetQuery, listOf(canonical.streetQuery))
        )
        assertEquals(
            VietnameseStreetFuzzyMatcher.phoneticKey("nguyen xi"),
            VietnameseStreetFuzzyMatcher.phoneticKey("nguyen xuy")
        )
    }

    @Test
    fun normalizesInitialsRhymesCaseAndWhitespace() {
        val pairs = listOf(
            "TRUONG" to "chuong", "xuan" to "suan", "giang" to "dang",
            "dang" to "rang", "nghe" to "nge", "ghe" to "ge", "ka" to "ca",
            "qa" to "ka", "phan" to "fan", "huynh" to "quynh", "tuy" to "ti",
            "tui" to "ty", "toa" to "tua", "toe" to "tue", "tay" to "tai", "tau" to "tao"
        )
        for ((left, right) in pairs) {
            assertEquals(
                left,
                VietnameseStreetFuzzyMatcher.phoneticKey(left),
                VietnameseStreetFuzzyMatcher.phoneticKey(right)
            )
        }
        assertEquals(
            VietnameseStreetFuzzyMatcher.phoneticKey("nguyen xi"),
            VietnameseStreetFuzzyMatcher.phoneticKey("  NGUYEN\t XI\n")
        )
    }

    @Test
    fun breaksPhoneticTiesByRawDistanceRegardlessOfCandidateOrder() {
        for (candidates in listOf(listOf("nguyen sy", "nguyen xi"), listOf("nguyen xi", "nguyen sy"))) {
            assertEquals("nguyen xi", VietnameseStreetFuzzyMatcher.findBestStreetMatch("nguyen xi", candidates))
        }
        for (candidates in listOf(listOf("nguyen xi", "nguyen suy"), listOf("nguyen suy", "nguyen xi"))) {
            assertEquals("nguyen suy", VietnameseStreetFuzzyMatcher.findBestStreetMatch("nguyen xuy", candidates))
        }
    }

    @Test
    fun rejectsNumberedStreetsBlankShortAndUnrelatedKeys() {
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("duong so 9", listOf("duong so 8")))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("1234", listOf("1235")))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("abc xyz", listOf("nguyen xi", "le loi")))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("  ", listOf("le loi")))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("le", listOf("le loi")))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("nguyen xi", emptyList()))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("nguyen xi", listOf("nguyen xi 1", "")))
    }

    @Test
    fun rejectsExcessTokensAndWeakShortNames() {
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("nguyen xi", listOf("nguyen xi van hanh")))
        assertNull(VietnameseStreetFuzzyMatcher.findBestStreetMatch("abcd efgh", listOf("abxd efyh")))
    }
}
