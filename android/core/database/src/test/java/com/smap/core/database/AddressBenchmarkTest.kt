package com.smap.core.database

import com.smap.core.database.sqlite.AddressIndex
import com.smap.core.database.sqlite.SqliteOfflinePoiDataSource
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.HouseAnchor
import com.smap.core.domain.poi.HouseLocator
import com.smap.core.domain.poi.VietnameseAddressParser
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A house observed by both POI and OSM must stay in one fold. */
class AddressBenchmarkTest {
    private data class Sample(val group: Long, val urban: Boolean, val house: HouseAnchor)
    private data class Fold(val training: List<HouseAnchor>, val hidden: List<HouseAnchor>, val urban: Boolean)

    @Test
    fun holdOutNumericAddresses() {
        val path = System.getenv("SMAP_BENCH_DB")
        assumeTrue(!path.isNullOrBlank())
        val files = requireNotNull(path).split(File.pathSeparator).map(::File)
        val reference = System.getenv("SMAP_REFERENCE_DB")?.let { File(it) }
        val heldOut = reference?.let { JdbcSqliteQueryExecutor(it).use(::sample) }
        files.forEach { runPack(it, heldOut) }
    }

    private data class Key(val number: Int, val lat: Int, val lon: Int, val poiId: Long?)

    private fun HouseAnchor.key() = Key(
        number.toInt(),
        (point.lat * E7).roundToInt(),
        (point.lon * E7).roundToInt(),
        poiId
    )

    private fun runPack(file: File, heldOut: Map<Key, Sample>?) {
        assertTrue(file.isFile)
        JdbcSqliteQueryExecutor(file).use { db ->
            val keys = heldOut ?: sample(db)
            val folds = prepare(db, keys)
            println("pack=${file.parentFile?.name} seed=$SEED reference=${keys.size}")
            smokeSearch(SqliteOfflinePoiDataSource(db))
            val index = AddressIndex(db)
            for (gap in GAPS) evaluate(index, folds, gap)
        }
    }

    private fun smokeSearch(source: SqliteOfflinePoiDataSource) {
        val hits = source.searchByFts("duong so 10", limit = 10)
        assertTrue(hits.any { it.province.isNotEmpty() && it.address.contains(it.province) })
        val queries = listOf(
            "142 Nguyễn Súy",
            "142 nguyen suyy",
            "49 d9 phu lam",
            "9999 Đường số 9 Phú Lâm",
            "68 Đường số 10, Bình Tân, TP.HCM",
            "Số 68 Đường số 10 Bình Tân",
            "68 Đường số 10, Bình Hưng Hòa B, Quận Bình Tân",
            "120 Nguyễn Trãi Quận 1",
            "37 Bến Lội, Bình Trị Đông A, Quận Bình Tân",
            "55 Đường Thắng Nhì, Thắng Hải, Hàm Tân, Bình Thuận"
        )
        for (text in queries) {
            val matches = source.addresses(VietnameseAddressParser.parse(text))
            println("query=$text result=${matches.map { it.address to it.confidence }}")
        }
    }

    private fun sample(db: JdbcSqliteQueryExecutor): Map<Key, Sample> {
        val random = Random(SEED)
        val seen = mutableSetOf<Pair<Long, Int>>()
        val selected = mutableMapOf<Key, Sample>()
        for (row in rows(db)) {
            if (seen.add(row.group to row.house.number.toInt()) && random.nextDouble() < FRACTION) {
                selected[row.house.key()] = row
            }
        }
        return selected
    }

    private fun prepare(db: JdbcSqliteQueryExecutor, heldOut: Map<Key, Sample>): List<Fold> {
        val seen = mutableSetOf<Key>()
        val folds = rows(db).groupBy { it.group }.values.map { group ->
            val houses = group.map { it.house }
            val targets = houses.filter { it.key() in heldOut && seen.add(it.key()) }
            val withheld = houses.filter { it.key() in heldOut }.map { it.number.toInt() }.toSet()
            Fold(houses.filterNot { it.number.toInt() in withheld }, targets, group.first().urban)
        }
        val missing = heldOut.filterKeys { it !in seen }
        println("unmatched=${missing.size}")
        return folds + missing.values.map { Fold(emptyList(), listOf(it.house), it.urban) }
    }

    private fun rows(db: JdbcSqliteQueryExecutor): List<Sample> = db.query(
        """
            SELECT h.group_id,h.number,h.lat,h.lon,h.line,h.m,h.offset_m,g.district,h.poi_id
            FROM house_points h JOIN address_areas g ON g.id=h.group_id
            WHERE h.number NOT GLOB '*[^0-9]*' AND h.number <> '' ORDER BY h.group_id,h.id
        """.trimIndent()
    ) { row ->
        val district = row.getString(DISTRICT).orEmpty()
        val house = HouseAnchor(
            row.getString(1).orEmpty(),
            GeoPoint(row.getDouble(2), row.getDouble(LON)),
            if (row.isNull(LINE)) null else row.getLong(LINE),
            row.getDouble(METRES),
            row.getDouble(OFFSET),
            if (row.isNull(POI_ID)) null else row.getLong(POI_ID)
        )
        Sample(row.getLong(0), district.startsWith("Quận ") || district.startsWith("Thành phố "), house)
    }

    private fun evaluate(index: AddressIndex, folds: List<Fold>, gap: Double) {
        val errors = listOf(Stats(), Stats(), Stats())
        for (fold in folds) {
            for (truth in fold.hidden) {
                val match = HouseLocator.locate(truth.number, fold.training, gap, index::segment)
                val error = match?.let { MapGeometryUtils.haversineMeters(truth.point, it.point) }
                if (gap == HouseLocator.MAX_GAP_METRES && match?.confidence != AddressConfidence.INTERPOLATED) {
                    errors.first().recordAlternative(truth, fold.training)
                }
                errors.first().add(match?.confidence, error)
                errors[if (fold.urban) 1 else 2].add(match?.confidence, error)
            }
        }
        errors.forEachIndexed { i, stats -> stats.report("gap=$gap area=$i") }
    }

    private class Stats {
        private val alternatives = mutableListOf<Double>()

        fun recordAlternative(truth: HouseAnchor, training: List<HouseAnchor>) {
            val alternative = HouseLocator.alternatives(truth.number, training).firstOrNull() ?: return
            alternatives.add(MapGeometryUtils.haversineMeters(truth.point, alternative.point))
        }
        private var total = 0
        private val errors = mutableListOf<Double>()
        private val nearest = mutableListOf<Double>()

        fun add(confidence: AddressConfidence?, distance: Double?) {
            total++
            when (confidence) {
                AddressConfidence.EXACT -> error("Hold-out leakage")
                AddressConfidence.INTERPOLATED -> errors.add(requireNotNull(distance))
                AddressConfidence.NEAREST_ANCHOR -> nearest.add(requireNotNull(distance))
                AddressConfidence.NEARBY_ADDRESS, AddressConfidence.STREET_ONLY, null -> Unit
            }
        }

        fun report(label: String) {
            assertTrue(total > 0)
            errors.sort()
            nearest.sort()
            alternatives.sort()
            fun List<Double>.p(q: Double) = getOrNull(ceil(q * size).toInt() - 1)
            println(
                "$label hidden=$total n=${errors.size} coverage=${errors.size.toDouble() / total} " +
                    "median=${errors.p(MEDIAN)} p90=${errors.p(P90)} nearest=${nearest.size} " +
                    "nearMedian=${nearest.p(MEDIAN)} nearP90=${nearest.p(P90)} " +
                    "alternatives=${alternatives.size} altMedian=${alternatives.p(MEDIAN)} " +
                    "altP90=${alternatives.p(P90)}"
            )
        }
    }

    private companion object {
        val GAPS = listOf(250.0, 500.0, 800.0)
        const val E7 = 1e7
        const val SEED = 202512
        const val FRACTION = 0.15
        const val MEDIAN = 0.5
        const val P90 = 0.9
        const val LON = 3
        const val LINE = 4
        const val METRES = 5
        const val OFFSET = 6
        const val DISTRICT = 7
        const val POI_ID = 8
    }
}
