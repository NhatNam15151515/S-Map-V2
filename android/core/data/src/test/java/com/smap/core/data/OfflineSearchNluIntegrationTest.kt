@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.nlu.QueryIntent
import com.smap.core.domain.nlu.QueryNluCategory
import com.smap.core.domain.nlu.QueryNluEngine
import com.smap.core.domain.nlu.QueryNluNormalizer
import com.smap.core.domain.nlu.StructuredSearchPlan
import com.smap.core.domain.poi.ParsedVietnameseQuery
import com.smap.core.domain.poi.VietnameseAddressParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineSearchNluIntegrationTest {
    private val userLocation = GeoPoint(10.776, 106.700)
    private val addrPin = PoiItem(
        poiKey = "addr-26",
        name = "26 Lê Thị Riêng",
        nameAscii = "26 le thi rieng",
        point = GeoPoint(10.771, 106.692),
        category = "address",
        street = "Lê Thị Riêng",
        houseNumber = "26",
        district = "Quận 1",
        isAddressPin = true
    )
    private val shop = PoiItem(
        poiKey = "bm-hh",
        name = "Bánh mì Huỳnh Hoa",
        nameAscii = "banh mi huynh hoa",
        point = GeoPoint(10.771, 106.692),
        category = "food",
        street = "Lê Thị Riêng",
        houseNumber = "26",
        district = "Quận 1",
        prominence = 110
    )
    private val cafe = PoiItem(
        poiKey = "hl-q3",
        name = "Highlands Coffee",
        nameAscii = "highlands coffee",
        point = GeoPoint(10.782, 106.688),
        category = "coffee",
        district = "Quận 3",
        prominence = 90
    )

    @Test
    fun nearbyCategoryUsesProgressiveRTreeRadiiAndRespectsProximity() = runTest {
        val nearGas = PoiItem("gas-1", "Petrolimex Gần", "petrolimex gan", GeoPoint(10.782, 106.700), category = "gas")
        val midGas = PoiItem("gas-2", "Petrolimex 4km", "petrolimex 4km", GeoPoint(10.812, 106.700), category = "gas")
        val farGas = PoiItem("gas-3", "Petrolimex 20km", "petrolimex 20km", GeoPoint(10.955, 106.700), category = "gas")
        val source = RecordingPoiSource(listOf(farGas, midGas, nearGas))
        val service = createService(
            source = source,
            plan = plan(
                raw = "đổ xăng gần đây",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.GAS,
                preferNearby = true
            )
        )

        val results = service.search("đổ xăng gần đây", userLocation = userLocation, limit = 10)
        assertEquals(listOf("gas-1", "gas-2"), results.map { it.poi.poiKey })
        assertTrue(source.boundsQueries.size >= 2)
    }

    @Test
    fun nearbyCategoryWithLandmarkUnionsDirectFtsAndPreservesProminentAmenity() = runTest {
        val choRay = PoiItem(
            poiKey = "bv-cr",
            name = "Bệnh viện Chợ Rẫy",
            nameAscii = "benh vien cho ray",
            point = GeoPoint(10.757, 106.660),
            category = "amenity",
            district = "Quận 5",
            prominence = 125
        )
        val clinic = PoiItem(
            poiKey = "pk-1",
            name = "Phòng khám Q5",
            nameAscii = "phong kham q5",
            point = GeoPoint(10.758, 106.662),
            category = "hospital",
            district = "Quận 5",
            prominence = 20
        )
        val source = RecordingPoiSource(listOf(choRay, clinic))
        val service = createService(
            source = source,
            plan = plan(
                raw = "bệnh viện chợ rẫy quận 5",
                intent = QueryIntent.NEARBY_CATEGORY,
                category = QueryNluCategory.HOSPITAL,
                poiName = "cho ray",
                adminArea = "quan 5",
                ftsKeywords = "cho ray quan 5"
            )
        )

        val results = service.search("bệnh viện chợ rẫy quận 5", userLocation = userLocation, limit = 10)
        assertEquals("bv-cr", results.first().poi.poiKey)
        assertTrue(source.categoryAreaQueries.isNotEmpty())
        assertTrue(source.ftsQueries.any { it.contains("cho ray") })
    }

    @Test
    fun addressPlanRoutesToAddressIndexAndFts() = runTest {
        val source = RecordingPoiSource(listOf(shop, cafe), addressPins = listOf(addrPin))
        val addressResults = createService(
            source,
            plan(
                raw = "26 lê thị riêng q1",
                intent = QueryIntent.ADDRESS,
                houseNumber = "26",
                street = "le thi rieng",
                adminArea = "q1",
                ftsKeywords = "26 le thi rieng q1"
            )
        ).search("26 lê thị riêng q1", userLocation)
        assertEquals("addr-26", addressResults.first().poi.poiKey)
        assertEquals("26", source.addressQueries.first().houseNumber)
    }

    @Test
    fun addressPlanNormalizesStreetKeyAndDoesNotLeakOtherWards() = runTest {
        val phuLamPin = PoiItem(
            "addr-pl-46",
            "46 Đường Số 9",
            "46 duong so 9",
            GeoPoint(10.7523, 106.6274),
            category = "address",
            address = "46 Đường Số 9, Phường Phú Lâm, Thành phố Hồ Chí Minh",
            street = "Đường Số 9",
            houseNumber = "46",
            ward = "Phường Phú Lâm",
            district = "Quận 6",
            isAddressPin = true
        )
        val wrongWard = PoiItem(
            "dien-hong-49",
            "Sửa Robot Hút Bụi",
            "sua robot hut bui",
            GeoPoint(10.768, 106.663),
            category = "shop",
            address = "49 Đường Số 9, Phường Diên Hồng, Thành phố Hồ Chí Minh",
            street = "Đường Số 9",
            houseNumber = "49",
            ward = "Phường Diên Hồng"
        )
        val wrongStreet = PoiItem(
            "thu-duc-48",
            "Tiệm gốm Sân Nhà",
            "tiem gom san nha",
            GeoPoint(10.821, 106.762),
            category = "shop",
            address = "49 Đường Số 48, Phường Phước Long, Quận 9",
            houseNumber = "49",
            ward = "Phường Phước Long",
            district = "Quận 9"
        )
        val source = RecordingPoiSource(listOf(wrongWard, wrongStreet), addressPins = listOf(phuLamPin))
        val fullPlan = plan(
            raw = "49 đường số 9 Phú Lâm",
            intent = QueryIntent.ADDRESS,
            houseNumber = "49",
            street = "duong so 9",
            adminArea = "phu lam",
            ftsKeywords = "49 duong so 9 phu lam"
        )
        val shortPlan = fullPlan.copy(rawQuery = "49 d9 phu lam", street = "d9", ftsKeywords = "49 d9 phu lam")

        val fullResults = createService(source, fullPlan).search("49 đường số 9 Phú Lâm", userLocation)
        val shortResults = createService(source, shortPlan).search("49 d9 phu lam", userLocation)

        assertEquals(listOf("so 9", "so 9"), source.addressQueries.map { it.streetQuery })
        assertEquals(listOf("addr-pl-46"), fullResults.map { it.poi.poiKey })
        assertEquals(listOf("addr-pl-46"), shortResults.map { it.poi.poiKey })
    }

    @Test
    fun hybridPlanCombinesPoiAndAddressLookup() = runTest {
        val source = RecordingPoiSource(listOf(shop, cafe), addressPins = listOf(addrPin))
        val hybridResults = createService(
            source,
            plan(
                raw = "bánh mì huỳnh hoa 26 lê thị riêng q1",
                intent = QueryIntent.HYBRID,
                category = QueryNluCategory.FOOD,
                poiName = "banh mi huynh hoa",
                houseNumber = "26",
                street = "le thi rieng",
                adminArea = "q1",
                ftsKeywords = "banh mi huynh hoa 26 le thi rieng q1"
            )
        ).search("bánh mì huỳnh hoa 26 lê thị riêng q1", userLocation)
        assertTrue(hybridResults.any { it.poi.poiKey == "bm-hh" })
    }

    @Test
    fun poiPlanRelaxesToPoiNameWhenNeeded() = runTest {
        val source = RecordingPoiSource(listOf(shop, cafe), addressPins = listOf(addrPin))
        val poiResults = createService(
            source,
            plan(
                raw = "highlands coffee quận 3",
                intent = QueryIntent.POI,
                category = QueryNluCategory.COFFEE,
                poiName = "highlands coffee",
                adminArea = "quan 3",
                ftsKeywords = "highlands coffee quan 3"
            )
        ).search("highlands coffee quận 3", userLocation)
        assertEquals("hl-q3", poiResults.first().poi.poiKey)
        assertTrue(source.ftsQueries.contains("highlands coffee"))
    }

    @Test
    fun lowConfidenceAndThrowingEngineFallBackToLegacySearch() = runTest {
        val localShop = PoiItem("shop-1", "Tiệm Hoa Lan", "tiem hoa lan", userLocation, category = "shop")
        val source = RecordingPoiSource(listOf(localShop))
        val lowConfidenceService = createService(
            source,
            plan(raw = "tiệm hoa lan", intent = QueryIntent.POI, confidence = 0.40, fallback = true)
        )
        assertEquals(listOf("shop-1"), lowConfidenceService.search("tiệm hoa lan").map { it.poi.poiKey })

        val throwingEngine = object : QueryNluEngine {
            override val isAvailable: Boolean = true
            override fun parse(rawQuery: String): StructuredSearchPlan? = error("boom")
        }
        val repo = MultiProvincePoiRepository({ listOf(source) }, { emptyList() })
        val resilientService = OfflineSearchService(repo, queryNluEngine = throwingEngine)
        assertEquals(listOf("shop-1"), resilientService.search("tiệm hoa lan").map { it.poi.poiKey })
    }

    private fun createService(source: RecordingPoiSource, plan: StructuredSearchPlan): OfflineSearchService {
        val repo = MultiProvincePoiRepository({ listOf(source) }, { emptyList() })
        val engine = object : QueryNluEngine {
            override val isAvailable: Boolean = true
            override fun parse(rawQuery: String): StructuredSearchPlan = plan
        }
        return OfflineSearchService(repo, queryNluEngine = engine)
    }

    @Suppress("LongParameterList")
    private fun plan(
        raw: String,
        intent: QueryIntent,
        category: QueryNluCategory = QueryNluCategory.NONE,
        preferNearby: Boolean = false,
        poiName: String = "",
        houseNumber: String = "",
        street: String = "",
        adminArea: String = "",
        ftsKeywords: String = "",
        confidence: Double = 0.95,
        fallback: Boolean = false
    ) = StructuredSearchPlan(
        rawQuery = raw,
        normalizedQuery = raw,
        intent = intent,
        category = category,
        preferNearby = preferNearby,
        poiName = poiName,
        houseNumber = houseNumber,
        street = street,
        adminArea = adminArea,
        ftsKeywords = ftsKeywords,
        confidence = confidence,
        intentConfidence = confidence,
        slotConfidence = confidence,
        fallbackRecommended = fallback
    )
}

private class RecordingPoiSource(
    private val pois: List<PoiItem>,
    private val addressPins: List<PoiItem> = emptyList()
) : OfflinePoiDataSource {
    val ftsQueries = mutableListOf<String>()
    val addressQueries = mutableListOf<ParsedVietnameseQuery>()
    val categoryAreaQueries = mutableListOf<Pair<Set<String>, String>>()
    val boundsQueries = mutableListOf<GeoBounds>()

    override fun isAvailable(): Boolean = true

    override fun addresses(query: ParsedVietnameseQuery): List<PoiItem> {
        addressQueries.add(query)
        val exact = addressPins.filter { it.houseNumber.equals(query.houseNumber, ignoreCase = true) }
        if (exact.isNotEmpty()) return exact
        val admin = QueryNluNormalizer.canonicalizeAdminText(query.adminFilter.orEmpty())
        return addressPins.filter { pin ->
            val pinStreet = VietnameseAddressParser.normalizeStreetKey(pin.street)
            val wardMatch = admin.isEmpty() || QueryNluNormalizer.canonicalizeAdminText(pin.ward).contains(admin)
            pin.street.isNotBlank() && query.streetQuery.isNotBlank() && pinStreet == query.streetQuery && wardMatch
        }
    }

    override fun searchByFts(query: String, limit: Int): List<PoiItem> {
        ftsQueries.add(query)
        val tokens = QueryNluNormalizer.canonicalizeAdminText(query).split(" ").filter { it.isNotBlank() }
        return pois.filter { poi ->
            val hay = QueryNluNormalizer.canonicalizeAdminText(
                "${poi.nameAscii} ${poi.street} ${poi.district} ${poi.houseNumber}"
            )
            tokens.all { token -> " $hay ".contains(" $token ") }
        }.take(limit)
    }

    override fun searchByCategoryAndArea(categories: Set<String>, areaQuery: String, limit: Int): List<PoiItem> {
        categoryAreaQueries.add(categories to areaQuery)
        val lowerCats = categories.map { it.lowercase() }.toSet()
        val canonicalArea = QueryNluNormalizer.canonicalizeAdminText(areaQuery)
        return pois.filter { poi ->
            poi.category.lowercase() in lowerCats &&
                QueryNluNormalizer.canonicalizeAdminText(poi.district).contains(canonicalArea)
        }.take(limit)
    }

    override fun queryInBounds(bounds: GeoBounds, category: String?, limit: Int): List<PoiItem> {
        boundsQueries.add(bounds)
        return pois.filter { bounds.contains(it.point) && (category == null || it.category == category) }.take(limit)
    }

    override fun queryInBoundsByCategories(bounds: GeoBounds, categories: Set<String>, limit: Int): List<PoiItem> {
        boundsQueries.add(bounds)
        val lowerCats = categories.map { it.lowercase() }.toSet()
        return pois.filter { bounds.contains(it.point) && it.category.lowercase() in lowerCats }.take(limit)
    }

    override fun getPoiById(poiKey: String): PoiItem? = pois.firstOrNull { it.poiKey == poiKey }
    override fun findStreets(prefix: String, limit: Int): List<String> = emptyList()
    override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> = emptyList()
    override fun close() = Unit
}
