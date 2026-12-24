@file:Suppress("MagicNumber")

package com.smap.core.domain.nlu

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiSearchRanker
import com.smap.core.domain.poi.VietnameseAddressParser
import kotlin.math.pow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueryNluDomainTest {
    @Test
    fun normalizerHandlesV41AlleysSuffixesAndDiacritics() {
        val sec = QueryNluNormalizer.normalizeQueryRich("12 sẹc 4a ngõ 6 ngách 12")
        assertEquals(listOf("12/4a", "6/12"), sec.asciiWords)

        val northern = QueryNluNormalizer.normalizeQueryRich("ngõ 6 ngách 12 hẻm 3 Đào Duy Anh")
        assertEquals(listOf("6/12/3", "dao", "duy", "anh"), northern.asciiWords)
        assertEquals(listOf("6/12/3", "đào", "duy", "anh"), northern.displayWords)

        val separate = QueryNluNormalizer.normalizeQueryRich("12 hẻm 47 Lý Sơn")
        assertEquals(listOf("12", "hem", "47", "ly", "son"), separate.asciiWords)

        val twoLetter = QueryNluNormalizer.normalizeQueryRich("260AB Lê Văn Sỹ, Quận 3")
        assertEquals(listOf("260ab", "le", "van", "sy", "quan", "3"), twoLetter.asciiWords)
        assertEquals(listOf(0, 0, 0, 0, 1, 0), twoLetter.commaBefore)

        val bits = QueryNluNormalizer.computeWordFeatureBits(
            twoLetter.asciiWords,
            twoLetter.displayWords,
            twoLetter.commaBefore
        )
        assertEquals(8, bits[0]) // alphanumeric house number 260ab
        assertEquals(64, bits[1]) // diacritic on "lê"
        assertEquals(1 + 16 + 64, bits[4]) // comma + admin + diacritic on "quận"
    }

    @Test
    fun normalizerCanonicalizesAdminAbbreviations() {
        assertEquals("quan 1", QueryNluNormalizer.canonicalizeAdminText("Q1"))
        assertEquals("quan 1", QueryNluNormalizer.canonicalizeAdminText("q.1"))
        assertEquals("phuong 5", QueryNluNormalizer.canonicalizeAdminText("P.5"))
        assertEquals("ho chi minh", QueryNluNormalizer.canonicalizeAdminText("TP.HCM"))
        assertEquals("huyen cu chi", QueryNluNormalizer.canonicalizeAdminText("H. Củ Chi"))
    }

    @Test
    fun streetKeyNormalizationAndWordBoundaryMatchingRejectFalseStreets() {
        assertEquals("so 9", VietnameseAddressParser.normalizeStreetKey("duong so 9"))
        assertEquals("so 9", VietnameseAddressParser.normalizeStreetKey("d9"))
        assertEquals("79 tan hoa dong", VietnameseAddressParser.normalizeStreetKey("hem 79 tan hoa dong"))
        assertEquals("nguyen trai", VietnameseAddressParser.normalizeStreetKey("ng. trai"))

        val validStreet = PoiItem(
            poiKey = "ok",
            name = "49 Đường Số 9",
            nameAscii = "49 duong so 9",
            point = GeoPoint(10.75, 106.62),
            address = "49 Đường Số 9, Phường Phú Lâm, Thành phố Hồ Chí Minh"
        )
        val wrongStreetNum = validStreet.copy(
            poiKey = "wrong-90",
            street = "Đường Số 90",
            address = "49 Đường Số 90, Phường Phú Lâm, Thành phố Hồ Chí Minh"
        )
        val wrongStreetAlias = validStreet.copy(
            poiKey = "wrong-48",
            street = "",
            address = "49 Đường Số 48, Ho Chi Minh City, Quận 9"
        )

        assertTrue(PoiSearchRanker.matchesStreet(validStreet, "so 9"))
        assertFalse(PoiSearchRanker.matchesStreet(wrongStreetNum, "so 9"))
        assertFalse(PoiSearchRanker.matchesStreet(wrongStreetAlias, "so 9"))
    }

    @Test
    fun tokenizerEncodesSubwordsWithFirstSubwordBit7() {
        val vocab = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]", "185/12", "lê", "##s")
        val tokenizer = QueryNluWordPieceTokenizer.fromLines(vocab)
        val encoded = tokenizer.encodeWordsWithFeatures(
            displayWords = listOf("185/12", "lês", "unknownword"),
            wordFeatBits = listOf(4, 64, 0)
        )
        assertArrayEquals(longArrayOf(2L, 4L, 5L, 6L, 1L, 3L), encoded.inputIds)
        assertArrayEquals(longArrayOf(1L, 1L, 1L, 1L, 1L, 1L), encoded.attentionMask)
        assertArrayEquals(longArrayOf(0L, 132L, 192L, 64L, 128L, 0L), encoded.featIds)
        assertArrayEquals(intArrayOf(-1, 0, 1, 1, 2, -1), encoded.wordIds)
    }

    @Test
    fun viterbiMatchesBruteForceExactScore() {
        val tags = 13
        val steps = 3
        val emissions = List(steps) { t -> FloatArray(tags) { k -> ((t * 7 + k * 5) % 11) * 0.25f - 1.0f } }
        val transitions = List(tags) { prev -> List(tags) { curr -> ((prev * 3 + curr * 2) % 7) * 0.2f - 0.6f } }
        val start = List(tags) { (it % 5) * 0.15 - 0.3 }
        val end = List(tags) { ((it + 2) % 5) * 0.15 - 0.2 }
        val crf = CrfParameters(transitions, start, end)

        val decoded = QueryNluDecoder.viterbiDecode(emissions, crf)

        var bestScore = Double.NEGATIVE_INFINITY
        var bestPath = intArrayOf()
        val total = tags.toDouble().pow(steps).toInt()
        for (code in 0 until total) {
            val t0 = code / (tags * tags)
            val t1 = (code / tags) % tags
            val t2 = code % tags
            val score = start[t0] + emissions[0][t0] +
                transitions[t0][t1] + emissions[1][t1] +
                transitions[t1][t2] + emissions[2][t2] +
                end[t2]
            if (score > bestScore) {
                bestScore = score
                bestPath = intArrayOf(t0, t1, t2)
            }
        }
        assertArrayEquals(bestPath, decoded)
    }

    @Test
    fun repairBioAndFallbackThresholdWork() {
        val repaired = QueryNluDecoder.repairBioSequence(listOf("I-POI", "I-POI", "O", "I-ADMIN", "I-STREET"))
        assertEquals(listOf("B-POI", "I-POI", "O", "B-ADMIN", "B-STREET"), repaired)

        val config = QueryNluConfig(
            vocabSize = 4,
            intents = QueryIntent.entries.map { it.wireName },
            categories = QueryNluCategory.entries.map { it.wireName },
            slotLabels = QueryNluDecoder.SLOT_LABELS,
            confidenceThreshold = NavigationConfig.QUERY_NLU_CONFIDENCE_THRESHOLD
        )
        val outputs = QueryNluDecoder.RawModelOutputs(
            intentLogits = floatArrayOf(0.4f, 0.2f, 0.2f, 0.2f),
            categoryLogits = floatArrayOf(2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            nearMeLogit = -2f,
            slotLogits = arrayOf(FloatArray(13), FloatArray(13) { if (it == 3) 4f else 0f }, FloatArray(13))
        )
        val plan = QueryNluDecoder.decodePrediction("12a", listOf("12a"), intArrayOf(-1, 0, -1), outputs, config)
        assertTrue(plan.fallbackRecommended)
        assertEquals(QueryIntent.ADDRESS, plan.intent)
        assertEquals("12a", plan.houseNumber)
        assertFalse(plan.preferNearby)
    }

    @Test
    fun rankWithPlanEnforcesAdminBoundaryProminenceAndNearbyProximity() {
        val user = GeoPoint(10.776, 106.700)
        val q1Prominent = PoiItem(
            poiKey = "q1",
            name = "Quán Phở A",
            nameAscii = "quan pho a",
            point = GeoPoint(10.780, 106.700),
            category = "food",
            district = "Quận 1",
            prominence = 120
        )
        val q10SamePrefix = PoiItem(
            poiKey = "q10",
            name = "Quán Phở B",
            nameAscii = "quan pho b",
            point = GeoPoint(10.777, 106.700),
            category = "food",
            district = "Quận 10",
            prominence = 20
        )
        val areaPlan = StructuredSearchPlan(
            rawQuery = "quan pho quan 1",
            normalizedQuery = "quan pho quan 1",
            intent = QueryIntent.NEARBY_CATEGORY,
            category = QueryNluCategory.FOOD,
            preferNearby = false,
            poiName = "",
            houseNumber = "",
            street = "",
            adminArea = "quan 1",
            ftsKeywords = "quan 1",
            confidence = 0.95,
            intentConfidence = 0.95,
            slotConfidence = 0.95,
            fallbackRecommended = false
        )
        val areaRanked = PoiSearchRanker.rankWithPlan(
            listOf(q10SamePrefix, q1Prominent),
            VietnameseAddressParser.parse(areaPlan.rawQuery),
            areaPlan,
            user
        )
        assertEquals("q1", areaRanked.first().poi.poiKey)

        val nearbyPlan = areaPlan.copy(adminArea = "", ftsKeywords = "", preferNearby = true)
        val close = q10SamePrefix.copy(poiKey = "close", point = GeoPoint(10.7765, 106.700), prominence = 20)
        val far = q1Prominent.copy(poiKey = "far", point = GeoPoint(10.850, 106.700), prominence = 100)
        val nearbyRanked = PoiSearchRanker.rankWithPlan(
            listOf(far, close),
            VietnameseAddressParser.parse("pho gan day"),
            nearbyPlan,
            user
        )
        assertEquals("close", nearbyRanked.first().poi.poiKey)
    }
}
