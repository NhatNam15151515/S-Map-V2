package com.smap.core.domain.poi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchCategoryCatalogTest {
    @Test
    fun allAndBlankReturnEmptySet() {
        assertEquals(emptySet<String>(), SearchCategoryCatalog.categoriesFor(null))
        assertEquals(emptySet<String>(), SearchCategoryCatalog.categoriesFor(""))
        assertEquals(emptySet<String>(), SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.ALL))
    }

    @Test
    fun quickChipsExpandToFullPoiCategoryTags() {
        assertTrue("cafe" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.COFFEE))
        assertTrue("fuel" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.GAS))
        assertTrue("restaurant" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.FOOD))
        assertTrue("pharmacy" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.PHARMACY))
        assertTrue("convenience" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.SUPERMARKET))
        assertTrue("parking" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.PARKING))
        assertTrue("bank" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.ATM))
        assertTrue("clinic" in SearchCategoryCatalog.categoriesFor(SearchCategoryCatalog.HOSPITAL))
    }

    @Test
    fun unknownCategoryFallsBackToLowercaseSelf() {
        assertEquals(setOf("museum"), SearchCategoryCatalog.categoriesFor(" Museum "))
    }
}
