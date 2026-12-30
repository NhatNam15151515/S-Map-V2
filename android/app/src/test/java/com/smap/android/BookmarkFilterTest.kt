package com.smap.android

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkFilterTest {
    private val favorite = savedPlace(
        label = SavedPlaceLabel.FAVORITE,
        name = "Cà phê Đà Lạt",
        address = "12 Nguyễn Huệ"
    )
    private val wantToGo = savedPlace(
        label = SavedPlaceLabel.WANT_TO_GO,
        name = "Bảo tàng Văn hóa",
        note = "Gửi xe ở hẻm bên cạnh"
    )
    private val home = savedPlace(label = SavedPlaceLabel.HOME, name = "Căn hộ")
    private val work = savedPlace(label = SavedPlaceLabel.WORK, name = "Văn phòng")
    private val places = listOf(favorite, wantToGo, home, work)

    @Test
    fun filtersBySavedList() {
        assertEquals(places, filter("", BookmarkPlaceFilter.ALL))
        assertEquals(listOf(favorite), filter("", BookmarkPlaceFilter.FAVORITE))
        assertEquals(listOf(wantToGo), filter("", BookmarkPlaceFilter.WANT_TO_GO))
        assertEquals(listOf(home, work), filter("", BookmarkPlaceFilter.HOME_AND_WORK))
    }

    @Test
    fun matchesVietnameseNameWithoutDiacritics() {
        assertEquals(listOf(favorite), filter("  CA PHE  DA LAT  "))
        assertEquals(listOf(wantToGo), filter("Bao tang Van hoa"))
    }

    @Test
    fun matchesVietnameseAddressAndNoteWithoutDiacritics() {
        assertEquals(listOf(favorite), filter("12 Nguyen Hue"))
        assertEquals(listOf(wantToGo), filter("gui xe o hem ben canh"))
        assertEquals(listOf(favorite), filter("da lat nguyen hue"))
    }

    @Test
    fun queryAndListFilterBothApply() {
        assertEquals(emptyList<SavedMapPlace>(), filter("Da Lat", BookmarkPlaceFilter.WANT_TO_GO))
        assertEquals(listOf(wantToGo), filter("hem ben canh", BookmarkPlaceFilter.WANT_TO_GO))
        assertEquals(listOf(work), filter("van phong", BookmarkPlaceFilter.HOME_AND_WORK))
        assertEquals(emptyList<SavedMapPlace>(), filter("khong ton tai"))
    }

    private fun filter(
        query: String,
        category: BookmarkPlaceFilter = BookmarkPlaceFilter.ALL
    ) = BookmarkFilter.filter(places, query, category)

    private fun savedPlace(
        label: SavedPlaceLabel,
        name: String,
        address: String = "",
        note: String = ""
    ) = SavedMapPlace(
        poi = PoiItem(
            poiKey = label.storageKey,
            name = name,
            nameAscii = "",
            point = GeoPoint(0.0, 0.0),
            category = "",
            address = address
        ),
        isRecentlyViewed = false,
        label = label,
        note = note
    )
}
