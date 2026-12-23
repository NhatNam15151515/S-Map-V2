@file:Suppress("MagicNumber")

package com.smap.core.database

import com.smap.core.database.sqlite.SqliteOfflinePoiDataSource
import com.smap.core.database.sqlite.SqliteOverlayDataSource
import com.smap.core.database.sqlite.SqliteQueryExecutor
import com.smap.core.database.sqlite.SqliteRow
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.poi.VietnameseAddressParser
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * JVM test executor backed by `org.xerial:sqlite-jdbc` (full FTS5 + R*Tree support).
 */
internal class JdbcSqliteQueryExecutor(
    private val dbFile: File
) : SqliteQueryExecutor {
    private var conn: Connection? = null

    override fun isAvailable(): Boolean = dbFile.exists() && dbFile.length() > 0L

    private fun open(): Connection? {
        if (!isAvailable()) return null
        val existing = conn
        if (existing != null && !existing.isClosed) return existing
        val opened = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        conn = opened
        return opened
    }

    override fun <T> query(sql: String, args: Array<String>, mapper: (SqliteRow) -> T): List<T> {
        val c = open() ?: return emptyList()
        val out = mutableListOf<T>()
        c.prepareStatement(sql).use { stmt ->
            args.forEachIndexed { idx, v -> stmt.setString(idx + 1, v) }
            stmt.executeQuery().use { rs ->
                val row = object : SqliteRow {
                    override fun getString(index: Int): String? = rs.getString(index + 1)
                    override fun getDouble(index: Int): Double = rs.getDouble(index + 1)
                    override fun getInt(index: Int): Int = rs.getInt(index + 1)
                    override fun getLong(index: Int): Long = rs.getLong(index + 1)
                    override fun isNull(index: Int): Boolean = rs.getObject(index + 1) == null
                }
                while (rs.next()) {
                    out.add(mapper(row))
                }
            }
        }
        return out
    }

    override fun tableExists(tableName: String): Boolean = query(
        sql = "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
        args = arrayOf(tableName)
    ) { true }.isNotEmpty()

    override fun close() {
        conn?.close()
        conn = null
    }
}

class OfflineSqliteEngineTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun opensBothGenerationsAndFiltersDistrictBeforeInterpolation() {
        val file = tempFolder.newFile()
        seedBasePoiDatabase(file)
        val query = VietnameseAddressParser.parse("68 Đường số 10, Bình Tân, TP.HCM")
        SqliteOfflinePoiDataSource(JdbcSqliteQueryExecutor(file)).use {
            assertTrue(it.addresses(query).isEmpty())
            assertEquals("", it.getPoiById("node/1")?.ward)
        }
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { db ->
            db.createStatement().use { stmt ->
                stmt.execute("ALTER TABLE pois ADD COLUMN ward TEXT DEFAULT 'Phường A'")
                stmt.execute("ALTER TABLE pois ADD COLUMN district TEXT DEFAULT 'Quận Bình Tân'")
                stmt.execute("ALTER TABLE pois ADD COLUMN province TEXT DEFAULT 'Thành phố Hồ Chí Minh'")
                stmt.execute("CREATE TABLE address_areas(id,street_key,street,ward,district,province)")
                stmt.execute(
                    "INSERT INTO address_areas VALUES(1,'so 10','Đường số 10','Phường A'," +
                        "'Quận Bình Tân','Thành phố Hồ Chí Minh')"
                )
                stmt.execute("CREATE TABLE address_anchor(id,group_id INTEGER,number,lat,lon,line,m,offset_m,poi_id)")
                stmt.execute(
                    "INSERT INTO address_anchor VALUES(1,1,'66',10,106,1,0,5,NULL),(2,1,'70',10,106,1,100,5,1)"
                )
                stmt.execute("CREATE TABLE legacy_area(id INTEGER PRIMARY KEY,names TEXT)")
                stmt.execute("INSERT INTO legacy_area VALUES(1,'Phường Bình Trị Đông A|Tỉnh Bình Dương')")
                stmt.execute("CREATE VIEW house_points AS SELECT *,1 AS legacy_id FROM address_anchor")
                stmt.execute("CREATE TABLE address_line(id INTEGER PRIMARY KEY,lat,lon,sx)")
                stmt.execute("INSERT INTO address_line VALUES(1,10,106,110000)")
                stmt.execute("CREATE TABLE address_vertex(line INTEGER,m REAL,x,y)")
                stmt.execute("INSERT INTO address_vertex VALUES(1,0,0,0),(1,100,100,0)")
            }
        }
        SqliteOfflinePoiDataSource(JdbcSqliteQueryExecutor(file)).use {
            assertEquals("Phường A", it.getPoiById("node/1")?.ward)
            val hit = it.addresses(query).single()
            assertEquals(AddressConfidence.INTERPOLATED, hit.confidence)
            assertTrue(hit.isAddressPin)
            assertEquals("68 Đường số 10, Phường A, Thành phố Hồ Chí Minh", hit.address)
            val legacy = VietnameseAddressParser.parse("Số 68 Đường số 10 Bình Trị Đông A, Quận Bình Tân")
            assertEquals(hit, it.addresses(legacy).single())
            assertEquals(hit, it.addresses(VietnameseAddressParser.parse("68 duong so 10 binh tan")).single())
            assertTrue(it.addresses(VietnameseAddressParser.parse("68 Đường số 10, Gò Vấp")).isEmpty())
            val nearby = it.addresses(VietnameseAddressParser.parse("71 d10 binh tan"))
            assertEquals(listOf("70", "66"), nearby.map { pin -> pin.houseNumber })
            assertTrue(nearby.all { pin -> pin.confidence == AddressConfidence.NEARBY_ADDRESS })
            assertEquals("Phở Hòa Pasteur", nearby.first().name)
            assertEquals("node/1", nearby.first().poiKey)
            assertEquals("70 Đường số 10, Phường A, Thành phố Hồ Chí Minh", nearby.first().address)
            assertFalse(nearby.first().isAddressPin)
            assertTrue(nearby.last().isAddressPin)
            val street = it.addresses(VietnameseAddressParser.parse("900 d10 binh tan")).single()
            assertEquals(AddressConfidence.STREET_ONLY, street.confidence)
            assertTrue(street.houseNumber.isEmpty())
            assertTrue(VietnameseAddressParser.oneTypo("nguyen suyy", "nguyen suy"))
            assertTrue(VietnameseAddressParser.oneTypo("nguyen syu", "nguyen suy"))
            assertTrue(!VietnameseAddressParser.oneTypo("so 10", "so 11"))
        }
    }

    @Test
    fun readsBasePoiDbV140AndCommunityOverlayInParallel() {
        val baseFile = File(tempFolder.root, "vietnam_poi.db")
        val overlayFile = File(tempFolder.root, "community_overlay.db")

        seedBasePoiDatabase(baseFile)
        seedOverlayDatabase(overlayFile)

        SqliteOfflinePoiDataSource(JdbcSqliteQueryExecutor(baseFile)).use { poi ->
            SqliteOverlayDataSource(JdbcSqliteQueryExecutor(overlayFile)).use { overlay ->
                assertTrue(poi.isAvailable())
                assertTrue(overlay.isAvailable())
                assertEquals("overlay-20261217", overlay.getVersion())

                val ftsHits = poi.searchByFts("pho hoa")
                assertEquals(1, ftsHits.size)
                assertEquals("Phở Hòa Pasteur", ftsHits.first().name)

                val hcmcBounds = GeoBounds(10.77, 10.80, 106.64, 106.70)
                assertEquals(1, poi.queryInBounds(hcmcBounds, category = "food").size)
                assertNotNull(poi.getPoiById("node/1"))
                assertEquals(listOf("Pasteur"), poi.findStreets("Pas"))
                assertEquals(1, poi.findHouseNumbers("Pasteur", "260").size)

                val hazards = overlay.queryHazardsInBounds(hcmcBounds)
                assertEquals(2, hazards.size)
                assertTrue(hazards.any { it.type == HazardType.SPEED_CAMERA })
                assertTrue(hazards.any { it.type == HazardType.RAILWAY_CROSSING })

                val signs = overlay.querySpeedSignsInBounds(hcmcBounds)
                assertEquals(1, signs.size)
                assertEquals(50, signs.first().speedLimitKmh)
                assertEquals(SpeedSource.USER_MANUAL, signs.first().source)

                val overlayPois = overlay.searchOverlayPois("doc lap")
                assertEquals(1, overlayPois.size)
                assertTrue(overlayPois.first().isCommunityOverlay)
            }
        }
    }

    @Test
    fun missingOverlayFileIsBackwardCompatibleAndReturnsEmpty() {
        val missing = File(tempFolder.root, "missing_overlay.db")
        SqliteOverlayDataSource(JdbcSqliteQueryExecutor(missing)).use { overlay ->
            assertFalse(overlay.isAvailable())
            assertEquals(null, overlay.getVersion())
            val bounds = GeoBounds(10.0, 11.0, 106.0, 107.0)
            assertTrue(overlay.queryHazardsInBounds(bounds).isEmpty())
            assertTrue(overlay.querySpeedSignsInBounds(bounds).isEmpty())
            assertTrue(overlay.queryOverlayPoisInBounds(bounds).isEmpty())
        }
    }

    private fun execAll(file: File, statements: List<String>) {
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            c.createStatement().use { st ->
                for (sql in statements) {
                    st.execute(sql)
                }
            }
        }
    }

    private fun seedBasePoiDatabase(file: File) {
        execAll(
            file,
            listOf(
                """
                CREATE TABLE pois (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, osm_id TEXT, name TEXT NOT NULL,
                    name_ascii TEXT NOT NULL, category TEXT, lat REAL NOT NULL, lon REAL NOT NULL,
                    address TEXT, street TEXT, housenumber TEXT, prominence INTEGER NOT NULL DEFAULT 5
                )
                """.trimIndent(),
                "CREATE VIRTUAL TABLE poi_fts USING fts5(name_ascii, address, content='pois', content_rowid='id')",
                "CREATE VIRTUAL TABLE poi_rtree USING rtree(id, min_lat, max_lat, min_lon, max_lon)",
                """
                INSERT INTO pois (id, osm_id, name, name_ascii, category, lat, lon, address, street, housenumber, prominence)
                VALUES (1, 'node/1', 'Phở Hòa Pasteur', 'pho hoa pasteur', 'food',
                        10.7885, 106.6892, '260C Pasteur', 'Pasteur', '260C', 9)
                """.trimIndent(),
                "INSERT INTO poi_fts (rowid, name_ascii, address) VALUES (1, 'pho hoa pasteur', '260c pasteur')",
                """
                INSERT INTO poi_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (1, 10.7885, 10.7885, 106.6892, 106.6892)
                """.trimIndent()
            )
        )
    }

    private fun seedOverlayDatabase(file: File) {
        execAll(
            file,
            listOf(
                "CREATE TABLE overlay_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
                "INSERT INTO overlay_meta (key, value) VALUES ('version', 'overlay-20261217')",
                """
                CREATE TABLE traffic_hazards (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, osm_id TEXT, hazard_type TEXT NOT NULL,
                    lat REAL NOT NULL, lon REAL NOT NULL, max_speed_kmh REAL, direction_deg REAL, name TEXT
                )
                """.trimIndent(),
                "CREATE VIRTUAL TABLE traffic_hazards_rtree USING rtree(id, min_lat, max_lat, min_lon, max_lon)",
                """
                INSERT INTO traffic_hazards (id, osm_id, hazard_type, lat, lon, max_speed_kmh, direction_deg, name)
                VALUES (1, 'cam/1', 'speed_camera', 10.7839, 106.6442, 50, 90, 'Camera Âu Cơ'),
                       (2, 'rail/1', 'railway_crossing', 10.7850, 106.6600, NULL, NULL, 'Đường sắt Lê Văn Sỹ')
                """.trimIndent(),
                """
                INSERT INTO traffic_hazards_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (1, 10.7839, 10.7839, 106.6442, 106.6442),
                       (2, 10.7850, 10.7850, 106.6600, 106.6600)
                """.trimIndent(),
                """
                CREATE TABLE speed_limit_signs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, lat REAL NOT NULL, lon REAL NOT NULL,
                    maxspeed_kmh INTEGER NOT NULL, heading_deg REAL, source TEXT NOT NULL,
                    sample_count INTEGER NOT NULL DEFAULT 1, confidence REAL NOT NULL DEFAULT 1.0
                )
                """.trimIndent(),
                "CREATE VIRTUAL TABLE speed_limit_signs_rtree USING rtree(id, min_lat, max_lat, min_lon, max_lon)",
                """
                INSERT INTO speed_limit_signs (id, lat, lon, maxspeed_kmh, heading_deg, source, sample_count, confidence)
                VALUES (1, 10.7840, 106.6450, 50, 90.0, 'community_user_manual', 3, 0.90)
                """.trimIndent(),
                """
                INSERT INTO speed_limit_signs_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (1, 10.7840, 10.7840, 106.6450, 106.6450)
                """.trimIndent(),
                """
                CREATE TABLE overlay_pois (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, osm_id TEXT, name TEXT NOT NULL,
                    name_ascii TEXT NOT NULL, category TEXT, lat REAL NOT NULL, lon REAL NOT NULL,
                    address TEXT, street TEXT, housenumber TEXT, prominence INTEGER NOT NULL DEFAULT 5
                )
                """.trimIndent(),
                "CREATE VIRTUAL TABLE overlay_pois_rtree USING rtree(id, min_lat, max_lat, min_lon, max_lon)",
                """
                INSERT INTO overlay_pois (id, osm_id, name, name_ascii, category, lat, lon, address, street, housenumber, prominence)
                VALUES (1, 'community:1', 'Cà Phê Độc Lập', 'ca phe doc lap', 'cafe',
                        10.7860, 106.6460, '10 Độc Lập', 'Độc Lập', '10', 5)
                """.trimIndent(),
                """
                INSERT INTO overlay_pois_rtree (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (1, 10.7860, 10.7860, 106.6460, 106.6460)
                """.trimIndent()
            )
        )
    }
}
