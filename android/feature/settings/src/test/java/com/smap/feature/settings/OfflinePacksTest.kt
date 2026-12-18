package com.smap.feature.settings

import com.smap.core.data.province.ProvinceStorageLayout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflinePacksTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun countsBaseAndOverlayIndependently() {
        val layout = ProvinceStorageLayout(folder.root)
        assertEquals(OfflinePacks(0, 0), layout.inventory())
        layout.provinceDir("HN").mkdirs()
        layout.tilesFile("HN").createNewFile()
        assertEquals(OfflinePacks(1, 0), layout.inventory())
        layout.overlayDbFile("HN").createNewFile()
        assertEquals(OfflinePacks(1, 1), layout.inventory())
    }
}
