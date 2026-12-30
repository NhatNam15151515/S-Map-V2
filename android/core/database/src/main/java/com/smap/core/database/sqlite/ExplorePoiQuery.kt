package com.smap.core.database.sqlite

import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.poi.ExplorePoiZoomPolicy
import com.smap.core.domain.poi.ExplorePoiZoomTier

internal class ExplorePoiQuery(val sql: String, val args: Array<String>)

internal class ExplorePoiTable(
    val name: String,
    val projection: String,
    val prominenceExpr: String,
    val hasSubCategory: Boolean
)

internal fun buildExplorePoiQuery(
    bounds: GeoBounds,
    tier: ExplorePoiZoomTier,
    table: ExplorePoiTable
): ExplorePoiQuery {
    val landmarks = ExplorePoiZoomPolicy.landmarkCategories
    val neighborhood = ExplorePoiZoomPolicy.neighborhoodCategories
    val preferredSubCategories = landmarks + neighborhood
    val excluded = ExplorePoiZoomTier.NON_POI_CATEGORIES
    val category = "LOWER(TRIM(COALESCE(p.category, '')))"
    val subCategory = if (table.hasSubCategory) "LOWER(TRIM(p.sub_category))" else "NULL"
    val sql = """
        WITH candidates AS (
            SELECT p.id, p.osm_id, COALESCE(${table.prominenceExpr}, 0) AS prominence,
                $category AS base_category, $subCategory AS sub_category
            $VIEWPORT_FROM_AND_WHERE
              AND TRIM(p.name) != ''
              AND $category NOT IN (${excluded.bindings()})
              AND p.osm_id NOT LIKE 'interpolated-address:%'
        ), classified AS (
            SELECT id, osm_id, prominence,
                CASE WHEN sub_category IN (${preferredSubCategories.bindings()})
                    THEN sub_category ELSE base_category END AS explore_category
            FROM candidates
        ), ranked AS (
            SELECT *,
                CASE
                    WHEN explore_category IN (${landmarks.bindings()}) THEN 0
                    WHEN explore_category IN (${neighborhood.bindings()}) THEN 1
                    ELSE 2
                END AS category_priority
            FROM classified
        ), top_ids AS MATERIALIZED (
            SELECT * FROM ranked
            WHERE category_priority <= CAST(? AS INTEGER) OR prominence >= CAST(? AS INTEGER)
            ORDER BY category_priority, prominence DESC, osm_id
            LIMIT ?
        )
        SELECT ${table.projection}, t.explore_category
        FROM top_ids t
        JOIN ${table.name} p ON p.id = t.id
        ORDER BY t.category_priority, t.prominence DESC, t.osm_id
    """.trimIndent()
    val args = buildList {
        add(bounds.minLat.toString())
        add(bounds.maxLat.toString())
        add(bounds.minLon.toString())
        add(bounds.maxLon.toString())
        addAll(excluded)
        addAll(preferredSubCategories)
        addAll(landmarks)
        addAll(neighborhood)
        add(tier.maxCategoryPriority.toString())
        add(ExplorePoiZoomPolicy.PROMINENCE_THRESHOLD.toString())
        add(tier.limit.toString())
    }
    return ExplorePoiQuery(sql, args.toTypedArray())
}

private fun Set<String>.bindings(): String = joinToString(",") { "?" }
