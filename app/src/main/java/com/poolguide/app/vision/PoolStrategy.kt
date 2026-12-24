package com.poolguide.app.vision

import kotlin.math.hypot

enum class BallGroup { SOLID, STRIPED, EIGHT, UNKNOWN }
enum class PlayerGroup { SOLID, STRIPED }

/** Explicitly supplied game state. Vision must not silently guess turn or group assignment. */
data class PoolGameState(
    val currentPlayerGroup: PlayerGroup? = null,
    val ownGroupRemaining: Int? = null,
    val opponentGroupRemaining: Int? = null,
    val tableOpen: Boolean = true,
    val eightBallOn: Boolean = false,
    val calledPocketIndex: Int? = null
)

data class StrategyBall(val center: ShotPoint, val group: BallGroup)
data class StrategyAdvice(
    val legalTargets: List<StrategyBall>,
    val eightBallLegal: Boolean,
    val recommendSafety: Boolean,
    val status: String
)

/**
 * Conservative 8-ball rule gate. This is not a full referee: turn, fouls,
 * break status and called-pocket rules must be supplied by a verified game-state source.
 */
object PoolStrategy {
    fun advise(
        balls: List<StrategyBall>,
        state: PoolGameState,
        cue: ShotPoint,
        pocketCenters: List<ShotPoint>
    ): StrategyAdvice {
        val eight = balls.filter { it.group == BallGroup.EIGHT }
        val ownRemaining = state.ownGroupRemaining
        val group = state.currentPlayerGroup
        val eightLegal = if (state.tableOpen) false
            else state.eightBallOn || (group != null && ownRemaining == 0)
        val legal = when {
            state.tableOpen -> balls.filter { it.group == BallGroup.SOLID || it.group == BallGroup.STRIPED }
            eightLegal -> eight
            group == null -> emptyList()
            else -> balls.filter { it.group == if (group == PlayerGroup.SOLID) BallGroup.SOLID else BallGroup.STRIPED }
        }
        val clearPot = legal.any { target ->
            pocketCenters.any { pocket ->
                !pathBlocked(cue, target.center, balls, target) &&
                    !pathBlocked(target.center, pocket, balls, target)
            }
        }
        val status = when {
            legal.isEmpty() && group == null && !state.tableOpen -> "Player group/turn unknown • strategy paused"
            legal.isEmpty() -> "No legal target identified • check game state"
            eightLegal -> "8-ball eligible • confirm called pocket and foul state"
            state.tableOpen -> "Open table • choose either group"
            else -> "Target only your assigned group"
        }
        return StrategyAdvice(legal, eightLegal, !clearPot && legal.isNotEmpty(), status)
    }

    private fun pathBlocked(a: ShotPoint, b: ShotPoint, balls: List<StrategyBall>, target: StrategyBall): Boolean {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val denom = dx * dx + dy * dy
        if (denom < 1e-9) return false
        return balls.any { ball ->
            if (ball === target) false else {
                val t = (((ball.center.x - a.x) * dx + (ball.center.y - a.y) * dy) / denom).coerceIn(0.0, 1.0)
                val px = a.x + t * dx
                val py = a.y + t * dy
                hypot(ball.center.x - px, ball.center.y - py) < 5.0
            }
        }
    }
}
