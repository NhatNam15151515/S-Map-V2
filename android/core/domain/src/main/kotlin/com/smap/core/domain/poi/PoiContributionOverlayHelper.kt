package com.smap.core.domain.poi

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.model.SourceTier
import java.text.Normalizer

/**
 * User-First Local Override merger:
 * - Priority: User Local Contribution (tier 2) > Base Data (`poi.db` / `overlay.db`, tier 0..1).
 * - Hides base records when edited (`UPDATE`), deleted (`DELETE`), or overlapped by a user `CREATE`
 *   at the same house-number + street or within [OVERLAP_RADIUS_METERS] with the same name/house.
 */
object PoiContributionOverlayHelper {
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private const val OVERLAP_RADIUS_METERS = 15.0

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
            when (c.actionType) {
                PoiActionType.DELETE -> {
                    val targetKey = c.targetPoiKey
                    if (!targetKey.isNullOrBlank()) {
                        byKey.remove(targetKey)
                    }
                    suppressOverlappingBase(byKey, c, excludeKey = targetKey)
                }

                PoiActionType.UPDATE -> {
                    val targetKey = c.targetPoiKey ?: continue
                    val existing = byKey[targetKey]
                    suppressOverlappingBase(byKey, c, excludeKey = targetKey)
                    byKey[targetKey] = mergeUpdatedItem(targetKey, existing, c)
                }

                PoiActionType.CREATE -> {
                    val key = "local:${c.clientId}"
                    suppressOverlappingBase(byKey, c, excludeKey = key)
                    byKey[key] = createLocalItem(key, c)
                }
            }
        }
        return byKey.values.toList()
    }

    private fun mergeUpdatedItem(
        targetKey: String,
        existing: PoiItem?,
        c: PoiContribution
    ): PoiItem {
        val asciiName = stripVietnameseDiacritics(c.name)
        return PoiItem(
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
            isCommunityOverlay = true,
            sourceTier = SourceTier.USER_VERIFIED.level
        )
    }

    private fun createLocalItem(key: String, c: PoiContribution): PoiItem = PoiItem(
        poiKey = key,
        name = c.name,
        nameAscii = stripVietnameseDiacritics(c.name),
        point = c.point,
        category = c.category,
        address = c.address,
        street = c.street,
        houseNumber = c.houseNumber,
        phone = c.phone,
        openingHours = c.openingHours,
        note = c.note,
        isCommunityOverlay = true,
        sourceTier = SourceTier.USER_VERIFIED.level
    )

    private fun suppressOverlappingBase(
        byKey: LinkedHashMap<String, PoiItem>,
        contrib: PoiContribution,
        excludeKey: String?
    ) {
        val contribStreet = stripVietnameseDiacritics(contrib.street)
        val contribHouse = stripVietnameseDiacritics(contrib.houseNumber)
        val contribName = stripVietnameseDiacritics(contrib.name)
        val keysToRemove = byKey.entries.mapNotNull { (key, item) ->
            if (key == excludeKey || item.sourceTier >= SourceTier.USER_VERIFIED.level) {
                return@mapNotNull null
            }
            val sameAddress = contribHouse.isNotEmpty() &&
                contribStreet.isNotEmpty() &&
                stripVietnameseDiacritics(item.houseNumber) == contribHouse &&
                stripVietnameseDiacritics(item.street) == contribStreet
            val closeSameEntity = MapGeometryUtils.haversineMeters(item.point, contrib.point) <=
                OVERLAP_RADIUS_METERS &&
                (
                    (contribName.isNotEmpty() && stripVietnameseDiacritics(item.name) == contribName) ||
                        (contribHouse.isNotEmpty() && stripVietnameseDiacritics(item.houseNumber) == contribHouse)
                    )
            if (sameAddress || closeSameEntity) key else null
        }
        keysToRemove.forEach { byKey.remove(it) }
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
