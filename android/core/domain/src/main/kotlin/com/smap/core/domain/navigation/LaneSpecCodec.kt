package com.smap.core.domain.navigation

import com.smap.core.domain.model.LaneDirection

/**
 * OSM-compatible `turn:lanes` encoder/decoder and multi-direction editor operations.
 * Format: lanes separated by `|` (left to right in travel direction),
 * multiple directions within one lane joined by `;` (`reverse`, `left`, `through`, `right`).
 */
object LaneSpecCodec {
    private const val MAX_LANES = 6

    val EDITOR_DIRECTIONS: List<LaneDirection> = listOf(
        LaneDirection.U_TURN_LEFT,
        LaneDirection.LEFT,
        LaneDirection.THROUGH,
        LaneDirection.RIGHT
    )

    val DEFAULT_LANES: List<Set<LaneDirection>> = listOf(
        setOf(LaneDirection.LEFT, LaneDirection.THROUGH),
        setOf(LaneDirection.THROUGH),
        setOf(LaneDirection.THROUGH, LaneDirection.RIGHT)
    )

    fun parseForEditor(rawSpec: String): List<Set<LaneDirection>> {
        val trimmed = rawSpec.trim().lowercase()
        val expanded = when (trimmed) {
            "", "mixed" -> "left;through|through|through;right"
            "moto_right" -> "left|through|through;right"
            "bridge_left" -> "left|left|right"
            "bridge_right" -> "left|right|right"
            else -> trimmed
        }
        val parsed = expanded.split('|').mapNotNull { laneToken ->
            val dirs = laneToken.split(';')
                .mapNotNull(::normalizeEditorDirection)
                .toSet()
            dirs.takeIf(Set<LaneDirection>::isNotEmpty)
        }
        return parsed.ifEmpty { DEFAULT_LANES }
    }

    fun encode(lanes: List<Set<LaneDirection>>): String {
        val normalized = lanes.filter(Set<LaneDirection>::isNotEmpty).ifEmpty { DEFAULT_LANES }
        return normalized.joinToString("|") { laneDirs ->
            EDITOR_DIRECTIONS
                .filter { it in laneDirs }
                .ifEmpty { listOf(LaneDirection.THROUGH) }
                .joinToString(";", transform = ::toOsmToken)
        }
    }

    fun toggleDirection(
        lanes: List<Set<LaneDirection>>,
        laneIndex: Int,
        direction: LaneDirection
    ): List<Set<LaneDirection>> {
        if (laneIndex !in lanes.indices || direction !in EDITOR_DIRECTIONS) return lanes
        val current = lanes[laneIndex]
        val updated = if (direction in current) {
            if (current.size <= 1) return lanes
            current - direction
        } else {
            current + direction
        }
        return lanes.toMutableList().apply { this[laneIndex] = updated }
    }

    fun addLane(lanes: List<Set<LaneDirection>>): List<Set<LaneDirection>> {
        if (lanes.size >= MAX_LANES) return lanes
        val suggested = when {
            lanes.isEmpty() -> setOf(LaneDirection.LEFT)
            lanes.size == 1 -> setOf(LaneDirection.RIGHT)
            else -> setOf(LaneDirection.THROUGH, LaneDirection.RIGHT)
        }
        return lanes + listOf(suggested)
    }

    fun removeLane(lanes: List<Set<LaneDirection>>, laneIndex: Int): List<Set<LaneDirection>> {
        if (lanes.size <= 1 || laneIndex !in lanes.indices) return lanes
        return lanes.toMutableList().apply { removeAt(laneIndex) }
    }

    private fun normalizeEditorDirection(token: String): LaneDirection? = when (token.trim()) {
        "reverse", "u_turn_left", "u_turn_right" -> LaneDirection.U_TURN_LEFT
        "left", "slight_left", "sharp_left", "merge_to_left" -> LaneDirection.LEFT
        "through", "straight", "none" -> LaneDirection.THROUGH
        "right", "slight_right", "sharp_right", "merge_to_right" -> LaneDirection.RIGHT
        else -> null
    }

    private fun toOsmToken(direction: LaneDirection): String = when (direction) {
        LaneDirection.U_TURN_LEFT, LaneDirection.U_TURN_RIGHT -> "reverse"
        LaneDirection.LEFT, LaneDirection.SLIGHT_LEFT -> "left"
        LaneDirection.THROUGH, LaneDirection.NONE -> "through"
        LaneDirection.RIGHT, LaneDirection.SLIGHT_RIGHT -> "right"
    }
}
