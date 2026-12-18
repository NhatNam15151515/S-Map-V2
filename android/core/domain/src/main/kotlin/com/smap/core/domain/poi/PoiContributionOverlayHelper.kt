package com.smap.core.domain.poi

import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import java.text.Normalizer

/**
 * Merges offline user POI contributions (CREATE / UPDATE) over base SQLite POIs
 * and supports Vietnamese diacritic-insensitive search + bounding box filtering.
 */
object PoiContributionOverlayHelper {
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun stripVietnameseDiacritics(input: String): String {
        val replaced = input.replace('Đ', 'D').replace('đ', 'd')
        val decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD)
        val ascii = DIACRITICS_REGEX.replace(decomposed, "")
        return MULTI_SPACE_REGEX.replace(ascii.trim().lowercase(), " ")
    }

    fun applyOverlay(
        basePois: List<PoiItem>,
        contributions: List<PoiContribution>
    ): List<PoiItem> {
        val byKey = LinkedHashMap<String, PoiItem>(basePois.size + contributions.size)
        for (poi in basePois) {
            byKey[poi.poiKey] = poi
        }

        for (c in contributions) {
            val asciiName = stripVietnameseDiacritics(c.name)
            when (c.actionType) {
                PoiActionType.UPDATE -> {
                    val targetKey = c.targetPoiKey ?: continue
                    val existing = byKey[targetKey]
                    byKey[targetKey] = PoiItem(
                        poiKey = targetKey,
                        name = c.name.ifBlank { existing?.name.orEmpty() },
                        nameAscii = asciiName.ifBlank { existing?.nameAscii.orEmpty() },
                        point = c.point,
                        category = c.category.ifBlank { existing?.category.orEmpty() },
                        address = c.address.ifBlank { existing?.address.orEmpty() },
                        street = c.street.ifBlank { existing?.street.orEmpty() },
                        houseNumber = c.houseNumber.ifBlank { existing?.houseNumber.orEmpty() },
                        phone = c.phone.ifBlank { existing?.phone.orEmpty() },
                        openingHours = c.openingHours.ifBlank { existing?.openingHours.orEmpty() },
                        note = c.note.ifBlank { existing?.note.orEmpty() },
                        isCommunityOverlay = true
                    )
                }

                PoiActionType.CREATE -> {
                    val key = "local:${c.clientId}"
                    byKey[key] = PoiItem(
                        poiKey = key,
                        name = c.name,
                        nameAscii = asciiName,
                        point = c.point,
                        category = c.category,
                        address = c.address,
                        street = c.street,
                        houseNumber = c.houseNumber,
                        phone = c.phone,
                        openingHours = c.openingHours,
                        note = c.note,
                        isCommunityOverlay = true
                    )
                }
            }
        }
        return byKey.values.toList()
    }

    fun filterPois(
        pois: List<PoiItem>,
        query: String = "",
        bounds: GeoBounds? = null
    ): List<PoiItem> {
        val normQuery = stripVietnameseDiacritics(query)
        return pois.filter { poi ->
            val boundsOk = bounds == null || bounds.contains(poi.point)
            val queryOk = normQuery.isEmpty() ||
                poi.nameAscii.contains(normQuery) ||
                stripVietnameseDiacritics(poi.address).contains(normQuery) ||
                stripVietnameseDiacritics(poi.street).contains(normQuery)
            boundsOk && queryOk
        }
    }
}
