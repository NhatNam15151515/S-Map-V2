package com.smap.core.data.province

import java.io.File

/**
 * Standardized offline map storage layout for Vietnam's 34 post-2025 provinces:
 * `<rootDir>/regions/provinces/<code_lower>/{tiles.pmtiles, graph.ghz, poi.db, overlay.db}`
 */
class ProvinceStorageLayout(
    private val rootDir: File
) {
    val provincesRootDir: File
        get() = File(rootDir, "$DIR_REGIONS/$DIR_PROVINCES")

    val nationalRootDir: File
        get() = File(rootDir, "$DIR_REGIONS/$DIR_NATIONAL")

    fun provinceDir(provinceCode: String): File = File(provincesRootDir, provinceCode.trim().lowercase())

    fun tilesFile(provinceCode: String): File = File(provinceDir(provinceCode), FILE_TILES)
    fun graphFile(provinceCode: String): File = File(provinceDir(provinceCode), FILE_GRAPH)
    fun poiDbFile(provinceCode: String): File = File(provinceDir(provinceCode), FILE_POI_DB)
    fun overlayDbFile(provinceCode: String): File = File(provinceDir(provinceCode), FILE_OVERLAY_DB)

    fun nationalPoiDbFile(): File = File(nationalRootDir, FILE_NATIONAL_POI_DB)
    fun nationalOverlayDbFile(): File = File(nationalRootDir, FILE_OVERLAY_DB)
    fun nationalGraphFile(): File = File(nationalRootDir, FILE_NATIONAL_GRAPH)

    fun isProvinceInstalled(provinceCode: String): Boolean {
        val dir = provinceDir(provinceCode)
        return dir.isDirectory &&
            (poiDbFile(provinceCode).exists() || tilesFile(provinceCode).exists() || graphFile(provinceCode).exists())
    }

    fun listInstalledProvinceCodes(): Set<String> {
        val root = provincesRootDir
        if (!root.isDirectory) return emptySet()
        return root.listFiles()
            ?.filter { it.isDirectory && !it.name.contains('.') && isProvinceInstalled(it.name) }
            ?.map { it.name.uppercase() }
            ?.toSet()
            .orEmpty()
    }

    companion object {
        const val DIR_REGIONS: String = "regions"
        const val DIR_PROVINCES: String = "provinces"
        const val DIR_NATIONAL: String = "national"

        const val FILE_TILES: String = "tiles.pmtiles"
        const val FILE_GRAPH: String = "graph.ghz"
        const val FILE_POI_DB: String = "poi.db"
        const val FILE_OVERLAY_DB: String = "overlay.db"
        const val FILE_NATIONAL_POI_DB: String = "vietnam_poi.db"
        const val FILE_NATIONAL_GRAPH: String = "vietnam.ghz"
    }
}
