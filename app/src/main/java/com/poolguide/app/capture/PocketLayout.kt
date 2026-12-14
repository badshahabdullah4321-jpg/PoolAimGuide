package com.poolguide.app.capture

import kotlin.math.hypot

/**
 * Six independently calibrated pocket-mouth anchors in table-ROI coordinates.
 * Values are normalized [0,1]. Defaults are provisional rail-edge anchors;
 * they must be calibrated for the active table skin/aspect before production use.
 */
data class PocketAnchor(val x: Float, val y: Float)

data class PocketLayout(val anchors: List<PocketAnchor>) {
    init {
        require(anchors.size == 6) { "A pool table must have six pocket anchors" }
        require(anchors.all { it.x in 0f..1f && it.y in 0f..1f }) {
            "Pocket anchors must be normalized to the table ROI"
        }
    }

    fun nearestPocketDistance(x: Float, y: Float, verticalScale: Float = 0.5f): Float =
        anchors.minOf { hypot(x - it.x, (y - it.y) * verticalScale) }

    companion object {
        val DEFAULT = PocketLayout(
            listOf(
                PocketAnchor(0f, 0f), PocketAnchor(0.5f, 0f), PocketAnchor(1f, 0f),
                PocketAnchor(0f, 1f), PocketAnchor(0.5f, 1f), PocketAnchor(1f, 1f)
            )
        )
    }
}
