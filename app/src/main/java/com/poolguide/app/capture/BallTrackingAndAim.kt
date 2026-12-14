package com.poolguide.app.capture

import kotlin.math.acos
import kotlin.math.hypot

data class TrackedBall(val id: Int, val ball: BallCandidate)
enum class PlayerGroup { OPEN, SOLIDS, STRIPES }
data class AimGuide(
    val cueX: Float,
    val cueY: Float,
    val ghostX: Float,
    val ghostY: Float,
    val objectX: Float,
    val objectY: Float,
    val pocketX: Float,
    val pocketY: Float,
    val score: Float,
    val bankX: Float? = null,
    val bankY: Float? = null,
    val shotType: String = "DIRECT",
    val bank2X: Float? = null,
    val bank2Y: Float? = null,
    val bank3X: Float? = null,
    val bank3Y: Float? = null,
    val bank4X: Float? = null,
    val bank4Y: Float? = null,
    val comboX: Float? = null,
    val comboY: Float? = null,
    val comboGhostX: Float? = null,
    val comboGhostY: Float? = null
)

/** Nearest-neighbour frame association with a short miss grace period. */
class BallTracker(
    private val maxDistance: Float = 0.075f,
    private val maxMisses: Int = 3,
    private val smoothing: Float = 0.65f
) {
    private data class Track(
        var id: Int,
        var ball: BallCandidate,
        var misses: Int = 0,
        var uncertainIdentityFrames: Int = 0
    )
    private data class Match(val trackIndex: Int, val detectionIndex: Int, val distance: Float)
    private val tracks = mutableListOf<Track>()
    private var nextId = 1

    /**
     * Global greedy association: choose the shortest compatible pairs first.
     * This avoids a nearby first track consuming a detection that is the only
     * viable match for another track. Cue identity is never transferred to an
     * object ball (or vice versa) when the detector briefly misclassifies it.
     */
    fun update(detections: List<BallCandidate>): List<TrackedBall> {
        tracks.forEach { it.misses++ }
        val matches = mutableListOf<Match>()
        tracks.forEachIndexed { trackIndex, track ->
            detections.forEachIndexed { detectionIndex, candidate ->
                if (!compatible(track.ball.kind, candidate.kind)) return@forEachIndexed
                val distance = hypot(
                    candidate.centerX - track.ball.centerX,
                    candidate.centerY - track.ball.centerY
                )
                if (distance < maxDistance) {
                    val classPenalty = if (track.ball.kind == candidate.kind ||
                        track.ball.kind == BallKind.UNKNOWN || candidate.kind == BallKind.UNKNOWN) 0f else 0.012f
                    matches += Match(trackIndex, detectionIndex, distance + classPenalty)
                }
            }
        }
        val usedTracks = mutableSetOf<Int>()
        val usedDetections = mutableSetOf<Int>()
        // Tracks with the fewest viable detections are matched first. This
        // prevents a flexible track from taking the only candidate available
        // to a constrained neighbouring track.
        val optionsPerTrack = matches.groupingBy { it.trackIndex }.eachCount()
        matches.sortedWith(
            compareBy<Match> { optionsPerTrack[it.trackIndex] ?: Int.MAX_VALUE }
                .thenBy { it.distance }
        ).forEach { match ->
            if (!usedTracks.add(match.trackIndex)) return@forEach
            if (!usedDetections.add(match.detectionIndex)) {
                usedTracks.remove(match.trackIndex)
                return@forEach
            }
            val track = tracks[match.trackIndex]
            val fresh = detections[match.detectionIndex]
            val old = track.ball
            // Keep a previously strong cue/8 identity through at most two
            // brief UNKNOWN frames (glare, animation or compression). Never
            // transfer those identities to a positively classified object.
            val uncertainSpecialFrame = fresh.kind == BallKind.UNKNOWN ||
                (old.kind == BallKind.EIGHT && fresh.kind == BallKind.DARK)
            val retainSpecialIdentity = uncertainSpecialFrame &&
                (old.kind == BallKind.CUE || old.kind == BallKind.EIGHT) &&
                track.uncertainIdentityFrames < 2
            if (uncertainSpecialFrame) track.uncertainIdentityFrames++
            else track.uncertainIdentityFrames = 0
            track.ball = fresh.copy(
                centerX = old.centerX * smoothing + fresh.centerX * (1f - smoothing),
                centerY = old.centerY * smoothing + fresh.centerY * (1f - smoothing),
                radius = old.radius * smoothing + fresh.radius * (1f - smoothing),
                kind = if (retainSpecialIdentity) old.kind else fresh.kind
            )
            track.misses = 0
        }
        tracks.removeAll { it.misses > maxMisses }
        detections.indices.filterNot { it in usedDetections }.forEach { index ->
            tracks += Track(nextId++, detections[index])
        }
        return tracks.filter { it.misses == 0 }.map { TrackedBall(it.id, it.ball) }
    }

    private fun compatible(previous: BallKind, current: BallKind): Boolean {
        if (previous == current) return true
        if (previous == BallKind.CUE) return current == BallKind.UNKNOWN
        if (current == BallKind.CUE) return previous == BallKind.UNKNOWN
        if (previous == BallKind.EIGHT) return current == BallKind.UNKNOWN || current == BallKind.DARK
        if (current == BallKind.EIGHT) return previous == BallKind.UNKNOWN || previous == BallKind.DARK
        // Object-ball classes can fluctuate with glare; preserve spatial identity
        // across those changes while keeping the cue ball separate.
        return true
    }

    fun reset() { tracks.clear(); nextId = 1 }
}

/**
 * Deterministic direct, one-to-four-cushion bank and two-object combination candidate planner.
 *
 * Coordinates are normalized to the detected table ROI. Route geometry is an ideal
 * rectangular-table approximation; spin, speed, cushion response and full game-state
 * inference are not estimated. The service withholds guidance when identity is uncertain.
 */
object AimPlanner {
    private data class ObjectRoute(
        val pocketX: Float,
        val pocketY: Float,
        val bankX: Float?,
        val bankY: Float?,
        val length: Float,
        val shotType: String,
        val bank2X: Float? = null,
        val bank2Y: Float? = null,
        val bank3X: Float? = null,
        val bank3Y: Float? = null,
        val bank4X: Float? = null,
        val bank4Y: Float? = null
    )

    fun plan(
        balls: List<BallCandidate>,
        tableWidthPx: Float,
        tableHeightPx: Float,
        playerGroup: PlayerGroup = PlayerGroup.OPEN,
        pocketLayout: PocketLayout = PocketLayout.DEFAULT
    ): AimGuide? {
        val cueCandidates = balls.filter { it.kind == BallKind.CUE && it.confidence >= 0.62f }
            .sortedByDescending { it.confidence }
        val cue = cueCandidates.firstOrNull() ?: return null
        // Multiple plausible white balls are an identity ambiguity, not a reason to
        // choose whichever happened to score a fraction higher.
        if (cueCandidates.size > 1 && cue.confidence - cueCandidates[1].confidence < 0.18f) return null
        if (tableWidthPx <= 0f || tableHeightPx <= 0f) return null
        val reliableObjects = balls.filter {
            it.kind != BallKind.CUE && it.kind != BallKind.UNKNOWN && it.confidence >= 0.58f
        }
        // Only a detected central medallion may promote a ball to EIGHT.
        // A generic dark shell is not sufficient evidence for the 8-ball.
        val eightBallCandidates = reliableObjects.filter { it.kind == BallKind.EIGHT }
        // A DARK classification is not enough to call the 8-ball, but it
        // is still an unresolved object ball and must block an 8-ball-only
        // recommendation until it is identified or disappears.
        val ordinaryObjects = reliableObjects.filter { it.kind != BallKind.EIGHT }
        // DARK is unresolved: it blocks an 8-ball-only recommendation, but must
        // never become a legal ordinary target until positively classified.
        val targetableObjects = ordinaryObjects.filter { it.kind != BallKind.DARK }
        val groupObjects = when (playerGroup) {
            PlayerGroup.OPEN -> targetableObjects
            PlayerGroup.SOLIDS -> targetableObjects.filter { it.kind == BallKind.SOLID }
            PlayerGroup.STRIPES -> targetableObjects.filter { it.kind == BallKind.STRIPED }
        }
        // COLORED means the detector saw a coloured disk but could not safely decide
        // solid vs stripe. If the assigned group appears empty while such a ball
        // remains, do not jump to the 8-ball.
        val ambiguousGroupBall = playerGroup != PlayerGroup.OPEN &&
            ordinaryObjects.any { it.kind == BallKind.COLORED }
        if (groupObjects.isEmpty() && ambiguousGroupBall) return null
        // Never skip the opponent's remaining group and jump to the 8-ball.
        // The black ball becomes a legal target only when every ordinary
        // object ball is cleared from the observed table.
        if (groupObjects.isEmpty() && ordinaryObjects.isNotEmpty()) return null
        val objects = if (groupObjects.isNotEmpty()) groupObjects else eightBallCandidates
        if (objects.isEmpty()) return null

        val radiusPx = cue.radius * tableWidthPx
        val cueX = cue.centerX * tableWidthPx
        val cueY = cue.centerY * tableHeightPx
        var best: AimGuide? = null
        for (obj in objects) {
            val ox = obj.centerX * tableWidthPx
            val oy = obj.centerY * tableHeightPx
            val cueX = cue.centerX * tableWidthPx
            val cueY = cue.centerY * tableHeightPx
            if (hypot(ox - cueX, oy - cueY) < radiusPx * 2.1f) continue

            for (pocket in pocketLayout.anchors) {
                val px = pocket.x
                val py = pocket.y
                val pocketPx = px * tableWidthPx
                val pocketPy = py * tableHeightPx
                val directDx = pocketPx - ox
                val directDy = pocketPy - oy
                val directLength = hypot(directDx, directDy)
                if (directLength >= radiusPx * 3f) {
                    val direct = ObjectRoute(px, py, null, null, directLength, "DIRECT")
                    best = chooseRoute(balls, cue, obj, direct, cueX, cueY, ox, oy, tableWidthPx, tableHeightPx, radiusPx, best)
                }

                for (rail in Rail.values()) {
                    val contact = bankContact(ox, oy, pocketPx, pocketPy, tableWidthPx, tableHeightPx, rail)
                        ?: continue
                    val first = hypot(contact.first - ox, contact.second - oy)
                    val second = hypot(pocketPx - contact.first, pocketPy - contact.second)
                    if (first < radiusPx * 2f || second < radiusPx * 2f) continue
                    val route = ObjectRoute(px, py, contact.first / tableWidthPx, contact.second / tableHeightPx,
                        first + second, "BANK")
                    best = chooseRoute(balls, cue, obj, route, cueX, cueY, ox, oy, tableWidthPx, tableHeightPx, radiusPx, best)
                }
                for (firstRail in Rail.values()) for (secondRail in Rail.values()) {
                    if ((firstRail == Rail.LEFT || firstRail == Rail.RIGHT) ==
                        (secondRail == Rail.LEFT || secondRail == Rail.RIGHT)) continue
                    val contacts = twoRailContact(ox, oy, pocketPx, pocketPy, tableWidthPx, tableHeightPx, firstRail, secondRail)
                        ?: continue
                    val firstLength = hypot(contacts.first.first - ox, contacts.first.second - oy)
                    val middleLength = hypot(contacts.second.first - contacts.first.first, contacts.second.second - contacts.first.second)
                    val lastLength = hypot(pocketPx - contacts.second.first, pocketPy - contacts.second.second)
                    if (minOf(firstLength, middleLength, lastLength) < radiusPx * 2f) continue
                    val route = ObjectRoute(
                        px, py,
                        contacts.first.first / tableWidthPx, contacts.first.second / tableHeightPx,
                        firstLength + middleLength + lastLength, "TWO_RAIL",
                        contacts.second.first / tableWidthPx, contacts.second.second / tableHeightPx
                    )
                    best = chooseRoute(balls, cue, obj, route, cueX, cueY, ox, oy, tableWidthPx, tableHeightPx, radiusPx, best)
                }
                for (r1 in Rail.values()) for (r2 in Rail.values()) for (r3 in Rail.values()) {
                    val contacts = multiRailContact(ox, oy, pocketPx, pocketPy, tableWidthPx, tableHeightPx, listOf(r1, r2, r3))
                        ?: continue
                    val points = contacts
                    val lengths = listOf(
                        hypot(points[0].first - ox, points[0].second - oy),
                        hypot(points[1].first - points[0].first, points[1].second - points[0].second),
                        hypot(points[2].first - points[1].first, points[2].second - points[1].second),
                        hypot(pocketPx - points[2].first, pocketPy - points[2].second)
                    )
                    if (lengths.minOrNull()!! < radiusPx * 2f) continue
                    val route = ObjectRoute(
                        px, py, points[0].first / tableWidthPx, points[0].second / tableHeightPx,
                        lengths.sum(), "THREE_RAIL",
                        points[1].first / tableWidthPx, points[1].second / tableHeightPx,
                        points[2].first / tableWidthPx, points[2].second / tableHeightPx
                    )
                    best = chooseRoute(balls, cue, obj, route, cueX, cueY, ox, oy, tableWidthPx, tableHeightPx, radiusPx, best)
                }
                for (r1 in Rail.values()) for (r2 in Rail.values())
                    for (r3 in Rail.values()) for (r4 in Rail.values()) {
                    val points = multiRailContact(
                        ox, oy, pocketPx, pocketPy, tableWidthPx, tableHeightPx, listOf(r1, r2, r3, r4)
                    ) ?: continue
                    val lengths = mutableListOf<Float>()
                    var previousX = ox
                    var previousY = oy
                    points.forEach { point ->
                        lengths.add(hypot(point.first - previousX, point.second - previousY).toFloat())
                        previousX = point.first
                        previousY = point.second
                    }
                    lengths.add(hypot(pocketPx - previousX, pocketPy - previousY).toFloat())
                    if (lengths.minOrNull()!! < radiusPx * 2f) continue
                    val route = ObjectRoute(
                        px, py, points[0].first / tableWidthPx, points[0].second / tableHeightPx,
                        lengths.sum(), "FOUR_RAIL",
                        points[1].first / tableWidthPx, points[1].second / tableHeightPx,
                        points[2].first / tableWidthPx, points[2].second / tableHeightPx,
                        points[3].first / tableWidthPx, points[3].second / tableHeightPx
                    )
                    best = chooseRoute(balls, cue, obj, route, cueX, cueY, ox, oy, tableWidthPx, tableHeightPx, radiusPx, best)
                }
            }
        }
        // Two-object combination candidates: cue -> first legal ball -> second legal
        // ball -> pocket. Keep these lower priority than direct and bank routes.
        if (objects.size >= 2) {
            for (first in objects) for (second in objects) {
                if (first === second) continue
                val firstX = first.centerX * tableWidthPx
                val firstY = first.centerY * tableHeightPx
                val secondX = second.centerX * tableWidthPx
                val secondY = second.centerY * tableHeightPx
                for (pocket in pocketLayout.anchors) {
                    val pocketX = pocket.x * tableWidthPx
                    val pocketY = pocket.y * tableHeightPx
                    val secondDx = pocketX - secondX
                    val secondDy = pocketY - secondY
                    val secondLength = hypot(secondDx, secondDy)
                    if (secondLength < radiusPx * 3f) continue
                    val ux = secondDx / secondLength
                    val uy = secondDy / secondLength
                    val secondGhostX = secondX - ux * radiusPx * 2f
                    val secondGhostY = secondY - uy * radiusPx * 2f
                    val firstDx = secondGhostX - firstX
                    val firstDy = secondGhostY - firstY
                    val firstLength = hypot(firstDx, firstDy)
                    if (firstLength < radiusPx * 2f) continue
                    val fx = firstDx / firstLength
                    val fy = firstDy / firstLength
                    val firstGhostX = firstX - fx * radiusPx * 2f
                    val firstGhostY = firstY - fy * radiusPx * 2f
                    if (firstGhostX !in 0f..tableWidthPx || firstGhostY !in 0f..tableHeightPx) continue
                    val cueDistance = hypot(firstGhostX - cueX, firstGhostY - cueY)
                    if (cueDistance < radiusPx * 2.1f) continue
                    val pathBlocked = balls.any { obstacle ->
                        val bx = obstacle.centerX * tableWidthPx
                        val by = obstacle.centerY * tableHeightPx
                        val clearance = radiusPx + obstacle.radius * tableWidthPx * 1.5f
                        val cuePathBlocked = obstacle !== cue && obstacle !== first &&
                            pointSegmentDistance(bx, by, cueX, cueY, firstGhostX, firstGhostY) < clearance
                        val firstToSecondBlocked = obstacle !== first && obstacle !== second &&
                            pointSegmentDistance(bx, by, firstX, firstY, secondGhostX, secondGhostY) < clearance
                        val secondToPocketBlocked = obstacle !== second &&
                            pointSegmentDistance(bx, by, secondX, secondY, pocketX, pocketY) < clearance
                        cuePathBlocked || firstToSecondBlocked || secondToPocketBlocked
                    }
                    if (pathBlocked) continue
                    val score = cueDistance + firstLength * 0.65f + secondLength * 0.55f +
                        hypot(tableWidthPx.toDouble(), tableHeightPx.toDouble()).toFloat() * 0.30f
                    val comboGuide = AimGuide(
                        cue.centerX, cue.centerY, firstGhostX / tableWidthPx, firstGhostY / tableHeightPx,
                        first.centerX, first.centerY, pocket.x, pocket.y, score,
                        shotType = "COMBO",
                        comboX = second.centerX, comboY = second.centerY,
                        comboGhostX = secondGhostX / tableWidthPx, comboGhostY = secondGhostY / tableHeightPx
                    )
                    if (best == null || score < best.score) best = comboGuide
                }
            }
        }
        return best
    }

    private enum class Rail { LEFT, RIGHT, TOP, BOTTOM }

    /** Unfolded rectangular-table path with two perpendicular cushion contacts. */
    private fun twoRailContact(
        ox: Float, oy: Float, px: Float, py: Float, width: Float, height: Float,
        first: Rail, second: Rail
    ): Pair<Pair<Float, Float>, Pair<Float, Float>>? {
        val firstIsVertical = first == Rail.LEFT || first == Rail.RIGHT
        val secondIsVertical = second == Rail.LEFT || second == Rail.RIGHT
        if (firstIsVertical == secondIsVertical) return null
        val imageX = when {
            first == Rail.LEFT || second == Rail.LEFT -> -px
            first == Rail.RIGHT || second == Rail.RIGHT -> 2f * width - px
            else -> px
        }
        val imageY = when {
            first == Rail.TOP || second == Rail.TOP -> -py
            first == Rail.BOTTOM || second == Rail.BOTTOM -> 2f * height - py
            else -> py
        }
        val dx = imageX - ox
        val dy = imageY - oy
        val tFirst: Float
        val tSecond: Float
        if (firstIsVertical) {
            val xEdge = if (first == Rail.LEFT) 0f else width
            val yEdge = if (second == Rail.TOP) 0f else height
            if (kotlin.math.abs(dx) < 0.0001f || kotlin.math.abs(dy) < 0.0001f) return null
            tFirst = (xEdge - ox) / dx
            tSecond = (yEdge - oy) / dy
        } else {
            val yEdge = if (first == Rail.TOP) 0f else height
            val xEdge = if (second == Rail.LEFT) 0f else width
            if (kotlin.math.abs(dx) < 0.0001f || kotlin.math.abs(dy) < 0.0001f) return null
            tFirst = (yEdge - oy) / dy
            tSecond = (xEdge - ox) / dx
        }
        if (tFirst <= 0f || tSecond <= tFirst || tSecond >= 1f) return null
        val firstPoint = (ox + dx * tFirst) to (oy + dy * tFirst)
        val unfoldedSecondX = ox + dx * tSecond
        val unfoldedSecondY = oy + dy * tSecond
        // Fold the second rail contact back from the adjacent unfolded table tile.
        val secondPoint = if (firstIsVertical) {
            val foldedX = if (first == Rail.RIGHT) 2f * width - unfoldedSecondX else -unfoldedSecondX
            foldedX to unfoldedSecondY
        } else {
            val foldedY = if (first == Rail.BOTTOM) 2f * height - unfoldedSecondY else -unfoldedSecondY
            unfoldedSecondX to foldedY
        }
        if (firstPoint.first !in 0f..width || firstPoint.second !in 0f..height ||
            secondPoint.first !in 0f..width || secondPoint.second !in 0f..height) return null
        return firstPoint to secondPoint
    }


    /** Exact unfolded-table path for a specified sequence of three cushion hits. */
    private fun multiRailContact(
        ox: Float, oy: Float, px: Float, py: Float, width: Float, height: Float, rails: List<Rail>
    ): List<Pair<Float, Float>>? {
        if (rails.size !in 3..4) return null
        var tileX = 0
        var tileY = 0
        rails.forEach { rail ->
            val evenX = kotlin.math.abs(tileX) % 2 == 0
            val evenY = kotlin.math.abs(tileY) % 2 == 0
            when (rail) {
                Rail.LEFT -> tileX += if (evenX) -1 else 1
                Rail.RIGHT -> tileX += if (evenX) 1 else -1
                Rail.TOP -> tileY += if (evenY) -1 else 1
                Rail.BOTTOM -> tileY += if (evenY) 1 else -1
            }
        }
        val endX = if (kotlin.math.abs(tileX) % 2 == 0) tileX * width + px else (tileX + 1) * width - px
        val endY = if (kotlin.math.abs(tileY) % 2 == 0) tileY * height + py else (tileY + 1) * height - py
        val dx = endX - ox
        val dy = endY - oy
        if (kotlin.math.abs(dx) < 0.0001f || kotlin.math.abs(dy) < 0.0001f) return null
        data class Crossing(val t: Float, val rail: Rail, val vertical: Boolean, val boundary: Int)
        val crossings = mutableListOf<Crossing>()
        val minTileX = kotlin.math.floor(minOf(ox, endX) / width).toInt()
        val maxTileX = kotlin.math.floor(maxOf(ox, endX) / width).toInt()
        for (k in (minTileX + 1)..maxTileX) {
            val t = (k * width - ox) / dx
            if (t <= 0.0001f || t >= 0.9999f) continue
            val before = if (dx > 0f) k - 1 else k
            val even = kotlin.math.abs(before) % 2 == 0
            val rail = if (dx > 0f) { if (even) Rail.RIGHT else Rail.LEFT }
                else { if (even) Rail.LEFT else Rail.RIGHT }
            crossings += Crossing(t, rail, true, k)
        }
        val minTileY = kotlin.math.floor(minOf(oy, endY) / height).toInt()
        val maxTileY = kotlin.math.floor(maxOf(oy, endY) / height).toInt()
        for (k in (minTileY + 1)..maxTileY) {
            val t = (k * height - oy) / dy
            if (t <= 0.0001f || t >= 0.9999f) continue
            val before = if (dy > 0f) k - 1 else k
            val even = kotlin.math.abs(before) % 2 == 0
            val rail = if (dy > 0f) { if (even) Rail.BOTTOM else Rail.TOP }
                else { if (even) Rail.TOP else Rail.BOTTOM }
            crossings += Crossing(t, rail, false, k)
        }
        val ordered = crossings.sortedBy { it.t }
        if (ordered.size != rails.size || ordered.map { it.rail } != rails) return null
        fun fold(value: Float, tile: Int, length: Float): Float =
            if (kotlin.math.abs(tile) % 2 == 0) value - tile * length else (tile + 1) * length - value
        return ordered.map { crossing ->
            val tBefore = (crossing.t - 0.00001f).coerceAtLeast(0f)
            val ux = ox + dx * tBefore
            val uy = oy + dy * tBefore
            val tx = kotlin.math.floor(ux / width).toInt()
            val ty = kotlin.math.floor(uy / height).toInt()
            val t = crossing.t
            val x = ox + dx * t
            val y = oy + dy * t
            fold(x, tx, width).coerceIn(0f, width) to fold(y, ty, height).coerceIn(0f, height)
        }
    }

    internal fun threeRailContactForTest(
        objectX: Float, objectY: Float, pocketX: Float, pocketY: Float,
        width: Float, height: Float, rails: List<String>
    ): List<Pair<Float, Float>>? {
        val parsed = rails.map { runCatching { Rail.valueOf(it) }.getOrNull() ?: return null }
        return multiRailContact(objectX, objectY, pocketX, pocketY, width, height, parsed)
    }

    internal fun fourRailContactForTest(
        objectX: Float, objectY: Float, pocketX: Float, pocketY: Float,
        width: Float, height: Float, rails: List<String>
    ): List<Pair<Float, Float>>? {
        if (rails.size != 4) return null
        val parsed = rails.map { runCatching { Rail.valueOf(it) }.getOrNull() ?: return null }
        return multiRailContact(objectX, objectY, pocketX, pocketY, width, height, parsed)
    }

    internal fun twoRailContactForTest(
        objectX: Float, objectY: Float, pocketX: Float, pocketY: Float,
        width: Float, height: Float, firstRail: String, secondRail: String
    ): Pair<Pair<Float, Float>, Pair<Float, Float>>? {
        val first = runCatching { Rail.valueOf(firstRail) }.getOrNull() ?: return null
        val second = runCatching { Rail.valueOf(secondRail) }.getOrNull() ?: return null
        return twoRailContact(objectX, objectY, pocketX, pocketY, width, height, first, second)
    }

    /** Returns the rail contact point for a one-cushion reflected-pocket path. */
    internal fun bankContact(
        objectX: Float,
        objectY: Float,
        pocketX: Float,
        pocketY: Float,
        width: Float,
        height: Float,
        railName: String
    ): Pair<Float, Float>? {
        val rail = runCatching { Rail.valueOf(railName) }.getOrNull() ?: return null
        return bankContact(objectX, objectY, pocketX, pocketY, width, height, rail)
    }

    private fun bankContact(
        ox: Float, oy: Float, px: Float, py: Float, width: Float, height: Float, rail: Rail
    ): Pair<Float, Float>? {
        val reflectedX: Float
        val reflectedY: Float
        when (rail) {
            Rail.LEFT -> { reflectedX = -px; reflectedY = py }
            Rail.RIGHT -> { reflectedX = 2f * width - px; reflectedY = py }
            Rail.TOP -> { reflectedX = px; reflectedY = -py }
            Rail.BOTTOM -> { reflectedX = px; reflectedY = 2f * height - py }
        }
        val dx = reflectedX - ox
        val dy = reflectedY - oy
        val t = when (rail) {
            Rail.LEFT -> if (kotlin.math.abs(dx) < 0.0001f) return null else -ox / dx
            Rail.RIGHT -> if (kotlin.math.abs(dx) < 0.0001f) return null else (width - ox) / dx
            Rail.TOP -> if (kotlin.math.abs(dy) < 0.0001f) return null else -oy / dy
            Rail.BOTTOM -> if (kotlin.math.abs(dy) < 0.0001f) return null else (height - oy) / dy
        }
        if (t <= 0f || t >= 1f) return null
        val x = ox + dx * t
        val y = oy + dy * t
        if (x !in 0f..width || y !in 0f..height) return null
        return x to y
    }

    private fun chooseRoute(
        balls: List<BallCandidate>, cue: BallCandidate, obj: BallCandidate, route: ObjectRoute,
        cueX: Float, cueY: Float, ox: Float, oy: Float,
        width: Float, height: Float, radiusPx: Float, currentBest: AimGuide?
    ): AimGuide? {
        val targetX = route.bankX?.times(width) ?: route.pocketX * width
        val targetY = route.bankY?.times(height) ?: route.pocketY * height
        val dx = targetX - ox
        val dy = targetY - oy
        val directionLength = hypot(dx, dy)
        if (directionLength <= 0.001f) return currentBest
        val ux = dx / directionLength
        val uy = dy / directionLength
        val ghostX = ox - ux * radiusPx * 2f
        val ghostY = oy - uy * radiusPx * 2f
        if (ghostX !in 0f..width || ghostY !in 0f..height) return currentBest

        val pocketX = route.pocketX * width
        val pocketY = route.pocketY * height
        val bankX = route.bankX?.times(width)
        val bankY = route.bankY?.times(height)
        val bank2X = route.bank2X?.times(width)
        val bank2Y = route.bank2Y?.times(height)
        val bank3X = route.bank3X?.times(width)
        val bank3Y = route.bank3Y?.times(height)
        val bank4X = route.bank4X?.times(width)
        val bank4Y = route.bank4Y?.times(height)
        val objectPath = buildList {
            add(ox to oy)
            if (bankX != null && bankY != null) add(bankX to bankY)
            if (bank2X != null && bank2Y != null) add(bank2X to bank2Y)
            if (bank3X != null && bank3Y != null) add(bank3X to bank3Y)
            if (bank4X != null && bank4Y != null) add(bank4X to bank4Y)
            add(pocketX to pocketY)
        }
        val blocked = balls.any { obstacle ->
            if (obstacle === cue || obstacle === obj) false
            else {
                val bx = obstacle.centerX * width
                val by = obstacle.centerY * height
                val clearance = radiusPx + obstacle.radius * width * 1.5f
                val cueBlocked = pointSegmentDistance(bx, by, cueX, cueY, ghostX, ghostY) < clearance
                val objectBlocked = objectPath.zipWithNext().any { (a, b) ->
                    pointSegmentDistance(bx, by, a.first, a.second, b.first, b.second) < clearance
                }
                cueBlocked || objectBlocked
            }
        }
        if (blocked) return currentBest

        val cueDistance = hypot(ghostX - cueX, ghostY - cueY)
        // Prefer fuller, more controllable contacts over very thin cuts. The
        // angle is measured between the cue's approach vector and the object's
        // intended first travel vector; it is a ranking heuristic, not a claim
        // to model spin, throw, speed or cushion physics.
        val incomingX = ghostX - cueX
        val incomingY = ghostY - cueY
        val outgoingX = targetX - ox
        val outgoingY = targetY - oy
        val incomingLength = hypot(incomingX, incomingY).coerceAtLeast(0.001f)
        val outgoingLength = hypot(outgoingX, outgoingY).coerceAtLeast(0.001f)
        val alignment = ((incomingX * outgoingX + incomingY * outgoingY) /
            (incomingLength * outgoingLength)).coerceIn(-1f, 1f)
        val cutAngleDegrees = Math.toDegrees(acos(alignment).toDouble()).toFloat()
        val tableDiagonal = hypot(width, height)
        val cutPenalty = tableDiagonal * (cutAngleDegrees / 90f) * 0.22f
        val visionConfidence = minOf(cue.confidence, obj.confidence).coerceIn(0f, 1f)
        val uncertaintyPenalty = tableDiagonal * (1f - visionConfidence) * 0.18f
        val bankPenalty = when (route.shotType) {
            "BANK" -> tableDiagonal * 0.12f
            "TWO_RAIL" -> tableDiagonal * 0.24f
            "THREE_RAIL" -> tableDiagonal * 0.38f
            "FOUR_RAIL" -> tableDiagonal * 0.52f
            else -> 0f
        }
        val score = cueDistance + route.length * 0.45f + bankPenalty +
            cutPenalty + uncertaintyPenalty
        val guide = AimGuide(
            cue.centerX, cue.centerY, ghostX / width, ghostY / height,
            obj.centerX, obj.centerY, route.pocketX, route.pocketY, score,
            route.bankX, route.bankY, route.shotType, route.bank2X, route.bank2Y,
            route.bank3X, route.bank3Y, route.bank4X, route.bank4Y
        )
        return if (currentBest == null || score < currentBest.score) guide else currentBest
    }

    private fun pointSegmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0.0001f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
