@file:Suppress("MagicNumber")

package com.smap.core.ai

import com.smap.core.ai.nlu.FileQueryNluModelSource
import com.smap.core.ai.nlu.OnnxQueryNluEngine
import com.smap.core.ai.nlu.QueryNluModelSource
import com.smap.core.domain.nlu.QueryIntent
import com.smap.core.domain.nlu.QueryNluCategory
import java.io.File
import java.io.IOException
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnnxQueryNluEngineParityTest {
    private data class DemoExpected(
        val rawQuery: String,
        val intent: QueryIntent,
        val category: QueryNluCategory,
        val preferNearby: Boolean,
        val poiName: String,
        val houseNumber: String,
        val street: String,
        val adminArea: String,
        val ftsKeywords: String,
        val pythonConfidence: Double
    )

    private val assetsDir = File("src/main/assets/query_nlu")

    @Test
    fun matchesAll15PythonV41DemoOutputs() {
        assertTrue("Missing assets dir: ${assetsDir.absolutePath}", assetsDir.isDirectory)
        OnnxQueryNluEngine(FileQueryNluModelSource(assetsDir)).use { engine ->
            assertTrue("Expected ONNX engine to load", engine.isAvailable)
            for (expected in PYTHON_DEMO_EXPECTATIONS) {
                val actual = engine.parse(expected.rawQuery)
                assertNotNull("Null plan for '${expected.rawQuery}'", actual)
                val plan = checkNotNull(actual)
                assertEquals("intent for '${expected.rawQuery}'", expected.intent, plan.intent)
                assertEquals("category for '${expected.rawQuery}'", expected.category, plan.category)
                assertEquals("preferNearby for '${expected.rawQuery}'", expected.preferNearby, plan.preferNearby)
                assertEquals("poiName for '${expected.rawQuery}'", expected.poiName, plan.poiName)
                assertEquals("houseNumber for '${expected.rawQuery}'", expected.houseNumber, plan.houseNumber)
                assertEquals("street for '${expected.rawQuery}'", expected.street, plan.street)
                assertEquals("adminArea for '${expected.rawQuery}'", expected.adminArea, plan.adminArea)
                assertEquals("ftsKeywords for '${expected.rawQuery}'", expected.ftsKeywords, plan.ftsKeywords)
                assertFalse("fallback for '${expected.rawQuery}'", plan.fallbackRecommended)
                val delta = abs(plan.confidence - expected.pythonConfidence)
                assertTrue(
                    "confidence drift for '${expected.rawQuery}': " +
                        "kt=${plan.confidence} py=${expected.pythonConfidence}",
                    delta <= CONFIDENCE_TOLERANCE
                )
            }
        }
    }

    @Test
    fun parsesV41BlindSpotPatternsAccurately() {
        OnnxQueryNluEngine(FileQueryNluModelSource(assetsDir)).use { engine ->
            val sec = checkNotNull(engine.parse("185 sẹc 12a lê văn sỹ q3"))
            assertEquals(QueryIntent.ADDRESS, sec.intent)
            assertEquals("185/12a", sec.houseNumber)
            assertEquals("le van sy", sec.street)
            assertEquals("q3", sec.adminArea)

            val northern = checkNotNull(engine.parse("ngõ 6 ngách 12 đào duy anh"))
            assertEquals(QueryIntent.ADDRESS, northern.intent)
            assertEquals("6/12", northern.houseNumber)
            assertEquals("dao duy anh", northern.street)

            val twoLetter = checkNotNull(engine.parse("260AB pasteur, quận 3"))
            assertEquals(QueryIntent.ADDRESS, twoLetter.intent)
            assertEquals("260ab", twoLetter.houseNumber)
            assertEquals("pasteur", twoLetter.street)

            val inverted = checkNotNull(engine.parse("quận 1 26 lê thị riêng"))
            assertEquals(QueryIntent.ADDRESS, inverted.intent)
            assertEquals("26", inverted.houseNumber)
            assertEquals("le thi rieng", inverted.street)
            assertEquals("quan 1", inverted.adminArea)

            val lateNight = checkNotNull(engine.parse("quán ăn đêm gần đây"))
            assertEquals(QueryIntent.NEARBY_CATEGORY, lateNight.intent)
            assertEquals(QueryNluCategory.FOOD, lateNight.category)
            assertTrue(lateNight.preferNearby)

            val stickyAdmin = checkNotNull(engine.parse("highlands coffee q1"))
            assertEquals(QueryIntent.POI, stickyAdmin.intent)
            assertEquals("highlands coffee", stickyAdmin.poiName)
            assertEquals("q1", stickyAdmin.adminArea)
        }
    }

    @Test
    fun missingAndCorruptSourcesFailClosedToNull() {
        val missingSource = object : QueryNluModelSource {
            override fun readModelBytes(): ByteArray = throw IOException("missing")
            override fun readVocabLines(): List<String> = emptyList()
            override fun readConfigText(): String = ""
        }
        OnnxQueryNluEngine(missingSource).use { engine ->
            assertFalse(engine.isAvailable)
            assertNull(engine.parse("cay xang gan day"))
        }

        val corruptSource = object : QueryNluModelSource {
            override fun readModelBytes(): ByteArray = byteArrayOf(0, 1, 2, 3)
            override fun readVocabLines(): List<String> = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]")
            override fun readConfigText(): String = "{not valid json"
        }
        OnnxQueryNluEngine(corruptSource).use { engine ->
            assertFalse(engine.isAvailable)
            assertNull(engine.parse("cay xang gan day"))
        }
    }

    private companion object {
        const val CONFIDENCE_TOLERANCE: Double = 0.01

        val PYTHON_DEMO_EXPECTATIONS: List<DemoExpected> = listOf(
            DemoExpected(
                rawQuery = "chỉ đường tới cây xăng gần đây",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.GAS,
                preferNearby = true,
                poiName = "",
                houseNumber = "",
                street = "",
                adminArea = "",
                ftsKeywords = "",
                pythonConfidence = 0.985
            ),
            DemoExpected(
                rawQuery = "đổ xăng gần đây",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.GAS,
                preferNearby = true,
                poiName = "",
                houseNumber = "",
                street = "",
                adminArea = "",
                ftsKeywords = "",
                pythonConfidence = 0.9853
            ),
            DemoExpected(
                rawQuery = "tìm quán phở ngon quận 1",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.FOOD,
                preferNearby = false,
                poiName = "",
                houseNumber = "",
                street = "",
                adminArea = "quan 1",
                ftsKeywords = "quan 1",
                pythonConfidence = 0.962
            ),
            DemoExpected(
                rawQuery = "rút tiền ở đâu gần nhất",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.ATM,
                preferNearby = true,
                poiName = "",
                houseNumber = "",
                street = "",
                adminArea = "",
                ftsKeywords = "",
                pythonConfidence = 0.9859
            ),
            DemoExpected(
                rawQuery = "bánh mì huỳnh hoa 26 lê thị riêng q1",
                intent = QueryIntent.HYBRID,
                category = QueryNluCategory.FOOD,
                preferNearby = false,
                poiName = "banh mi huynh hoa",
                houseNumber = "26",
                street = "le thi rieng",
                adminArea = "q1",
                ftsKeywords = "banh mi huynh hoa 26 le thi rieng q1",
                pythonConfidence = 0.8945
            ),
            DemoExpected(
                rawQuery = "185 xuyệt 12 ni sư huỳnh liên tân bình",
                intent = QueryIntent.ADDRESS,
                category = QueryNluCategory.NONE,
                preferNearby = false,
                poiName = "",
                houseNumber = "185/12",
                street = "ni su huynh lien",
                adminArea = "tan binh",
                ftsKeywords = "185/12 ni su huynh lien tan binh",
                pythonConfidence = 0.9794
            ),
            DemoExpected(
                rawQuery = "Số 68 Đường số 10 Bình Tân",
                intent = QueryIntent.ADDRESS,
                category = QueryNluCategory.NONE,
                preferNearby = false,
                poiName = "",
                houseNumber = "68",
                street = "duong so 10",
                adminArea = "binh tan",
                ftsKeywords = "68 duong so 10 binh tan",
                pythonConfidence = 0.9844
            ),
            DemoExpected(
                rawQuery = "142 nguyen suyy tan phu",
                intent = QueryIntent.ADDRESS,
                category = QueryNluCategory.NONE,
                preferNearby = false,
                poiName = "",
                houseNumber = "142",
                street = "nguyen suyy",
                adminArea = "tan phu",
                ftsKeywords = "142 nguyen suyy tan phu",
                pythonConfidence = 0.9714
            ),
            DemoExpected(
                rawQuery = "49 d9 phu lam",
                intent = QueryIntent.ADDRESS,
                category = QueryNluCategory.NONE,
                preferNearby = false,
                poiName = "",
                houseNumber = "49",
                street = "d9",
                adminArea = "phu lam",
                ftsKeywords = "49 d9 phu lam",
                pythonConfidence = 0.9153
            ),
            DemoExpected(
                rawQuery = "highlands coffee quan 3",
                intent = QueryIntent.POI,
                category = QueryNluCategory.COFFEE,
                preferNearby = false,
                poiName = "highlands coffee",
                houseNumber = "",
                street = "",
                adminArea = "quan 3",
                ftsKeywords = "highlands coffee quan 3",
                pythonConfidence = 0.9755
            ),
            DemoExpected(
                rawQuery = "quận 3 phở hòa pasteur",
                intent = QueryIntent.POI,
                category = QueryNluCategory.FOOD,
                preferNearby = false,
                poiName = "pho hoa pasteur",
                houseNumber = "",
                street = "",
                adminArea = "quan 3",
                ftsKeywords = "pho hoa pasteur quan 3",
                pythonConfidence = 0.9802
            ),
            DemoExpected(
                rawQuery = "nhà thuốc gần đây",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.HOSPITAL,
                preferNearby = true,
                poiName = "",
                houseNumber = "",
                street = "",
                adminArea = "",
                ftsKeywords = "",
                pythonConfidence = 0.9865
            ),
            DemoExpected(
                rawQuery = "chỗ ngủ đà lạt",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.HOTEL,
                preferNearby = false,
                poiName = "",
                houseNumber = "",
                street = "",
                adminArea = "da lat",
                ftsKeywords = "da lat",
                pythonConfidence = 0.9872
            ),
            DemoExpected(
                rawQuery = "37 Bến Lội, Bình Trị Đông A, Quận Bình Tân",
                intent = QueryIntent.ADDRESS,
                category = QueryNluCategory.NONE,
                preferNearby = false,
                poiName = "",
                houseNumber = "37",
                street = "ben loi",
                adminArea = "binh tri dong a quan binh tan",
                ftsKeywords = "37 ben loi binh tri dong a quan binh tan",
                pythonConfidence = 0.9641
            ),
            DemoExpected(
                rawQuery = "55 Đường Thắng Nhì, Thắng Hải, Hàm Tân, Bình Thuận",
                intent = QueryIntent.ADDRESS,
                category = QueryNluCategory.NONE,
                preferNearby = false,
                poiName = "",
                houseNumber = "55",
                street = "duong thang nhi",
                adminArea = "thang hai ham tan binh thuan",
                ftsKeywords = "55 duong thang nhi thang hai ham tan binh thuan",
                pythonConfidence = 0.9822
            )
        )
    }
}
