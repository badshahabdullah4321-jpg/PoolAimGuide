package com.poolguide.app.capture

enum class TableGroup { SOLIDS, STRIPES }
enum class RuleResult { CONTINUE_TURN, SWITCH_TURN, FOUL, WIN, LOSS, NEEDS_CALL }

data class GameState(
    val activePlayer: Int = 0,
    val groups: Map<Int, TableGroup> = emptyMap(),
    val remainingSolids: Int = 7,
    val remainingStripes: Int = 7,
    val gameOver: Boolean = false,
    val ballInHandFor: Int? = null
) {
    init {
        require(activePlayer in 0..1)
        require(remainingSolids in 0..7 && remainingStripes in 0..7)
        require(groups.keys.all { it in 0..1 })
        require(ballInHandFor == null || ballInHandFor in 0..1)
    }
}

data class ShotFacts(
    val firstContact: BallKind?,
    val pocketed: List<BallKind> = emptyList(),
    val cueScratch: Boolean = false,
    val eightPocketed: Boolean = false,
    val calledPocketMatched: Boolean? = null,
    val isBreak: Boolean = false,
    val railContactsAfterFirst: Int = 0,
    val groupChoice: TableGroup? = null
)

data class RuleDecision(
    val result: RuleResult,
    val nextState: GameState,
    val reason: String,
    val foul: Boolean = false
)

/**
 * Deterministic eight-ball rules evaluator. It evaluates observed shot facts;
 * it does not pretend that screen pixels alone have already identified first
 * contact, a called pocket, or the player's turn.
 */
object PoolGameRules {
    fun evaluate(state: GameState, shot: ShotFacts): RuleDecision {
        if (state.gameOver) return RuleDecision(RuleResult.NEEDS_CALL, state, "Game is already over.")
        val player = state.activePlayer
        val opponent = 1 - player
        val assigned = state.groups[player]
        val ownRemaining = when (assigned) {
            TableGroup.SOLIDS -> state.remainingSolids
            TableGroup.STRIPES -> state.remainingStripes
            null -> 7
        }
        val legalFirst = when {
            shot.isBreak -> shot.firstContact != null && shot.firstContact != BallKind.CUE
            assigned == null -> shot.firstContact != null &&
                shot.firstContact != BallKind.CUE && shot.firstContact != BallKind.EIGHT
            ownRemaining > 0 -> when (assigned) {
                TableGroup.SOLIDS -> shot.firstContact == BallKind.SOLID
                TableGroup.STRIPES -> shot.firstContact == BallKind.STRIPED
            }
            else -> shot.firstContact == BallKind.EIGHT
        }
        if (shot.isBreak && (shot.eightPocketed || BallKind.EIGHT in shot.pocketed)) {
            return RuleDecision(
                RuleResult.NEEDS_CALL,
                state,
                "Eight-ball pocketed on the break: apply the table's agreed re-spot or re-rack rule."
            )
        }
        if (shot.eightPocketed || BallKind.EIGHT in shot.pocketed) {
            val cleared = assigned != null && ownRemaining == 0
            if (cleared && !shot.cueScratch && shot.firstContact == BallKind.EIGHT &&
                shot.calledPocketMatched == null) {
                return RuleDecision(RuleResult.NEEDS_CALL, state, "Called pocket is unknown; cannot decide the 8-ball result.")
            }
            val won = cleared && shot.calledPocketMatched == true && !shot.cueScratch &&
                (shot.firstContact == BallKind.EIGHT)
            val next = state.copy(gameOver = true)
            return RuleDecision(
                if (won) RuleResult.WIN else RuleResult.LOSS,
                next,
                if (won) "Eight-ball legally pocketed in the called pocket."
                else "Eight-ball pocketed before clearing the group, on a scratch, after wrong first contact, or in the wrong pocket."
            )
        }
        if (shot.cueScratch) {
            val next = state.copy(activePlayer = opponent, ballInHandFor = opponent)
            return RuleDecision(RuleResult.FOUL, next, "Cue-ball scratch: turn passes to opponent with ball in hand.", true)
        }
        if (!legalFirst) {
            val next = state.copy(activePlayer = opponent, ballInHandFor = opponent)
            return RuleDecision(RuleResult.FOUL, next, "Wrong first contact or no object-ball contact.", true)
        }
        val anyObjectPocketed = shot.pocketed.isNotEmpty() || shot.eightPocketed
        val legalBreakResult = !shot.isBreak || anyObjectPocketed || shot.railContactsAfterFirst >= 4
        val legalNormalResult = shot.isBreak || anyObjectPocketed || shot.railContactsAfterFirst >= 1
        if (!legalBreakResult || !legalNormalResult) {
            val next = state.copy(activePlayer = opponent, ballInHandFor = opponent)
            return RuleDecision(
                RuleResult.FOUL,
                next,
                if (shot.isBreak) "Illegal break: no ball pocketed and fewer than four object balls reached a rail."
                else "No ball was pocketed and no ball reached a rail after first contact.",
                true
            )
        }

        if (shot.isBreak && !anyObjectPocketed) {
            return RuleDecision(
                RuleResult.NEEDS_CALL,
                state,
                "Legal break without a pocket: opponent may accept the table or request a re-break."
            )
        }

        var next = state.copy(ballInHandFor = null)
        if (assigned == null && !shot.isBreak) {
            val solidsPocketed = shot.pocketed.any { it == BallKind.SOLID }
            val stripesPocketed = shot.pocketed.any { it == BallKind.STRIPED }
            val inferredGroup = when {
                solidsPocketed && stripesPocketed -> shot.groupChoice
                solidsPocketed -> TableGroup.SOLIDS
                stripesPocketed -> TableGroup.STRIPES
                else -> null
            }
            if (shot.groupChoice != null && inferredGroup != null && shot.groupChoice != inferredGroup) {
                return RuleDecision(
                    RuleResult.NEEDS_CALL,
                    state,
                    "Selected group conflicts with the only group pocketed on the open-table shot."
                )
            }
            if (solidsPocketed && stripesPocketed && inferredGroup == null) {
                return RuleDecision(
                    RuleResult.NEEDS_CALL,
                    state,
                    "Both groups were pocketed on the open-table shot; player group choice is required."
                )
            }
            if (inferredGroup != null) {
                val chosenWasPocketed = when (inferredGroup) {
                    TableGroup.SOLIDS -> solidsPocketed
                    TableGroup.STRIPES -> stripesPocketed
                }
                if (!chosenWasPocketed) {
                    return RuleDecision(
                        RuleResult.NEEDS_CALL,
                        state,
                        "Selected group was not pocketed; player group choice needs confirmation."
                    )
                }
                next = next.copy(groups = next.groups + mapOf(
                    player to inferredGroup,
                    opponent to if (inferredGroup == TableGroup.SOLIDS) TableGroup.STRIPES else TableGroup.SOLIDS
                ))
            }
        }
        val solids = (next.remainingSolids - shot.pocketed.count { it == BallKind.SOLID }).coerceAtLeast(0)
        val stripes = (next.remainingStripes - shot.pocketed.count { it == BallKind.STRIPED }).coerceAtLeast(0)
        next = next.copy(remainingSolids = solids, remainingStripes = stripes)
        val pocketedOwn = when (next.groups[player]) {
            TableGroup.SOLIDS -> shot.pocketed.any { it == BallKind.SOLID }
            TableGroup.STRIPES -> shot.pocketed.any { it == BallKind.STRIPED }
            null -> shot.pocketed.any { it == BallKind.SOLID || it == BallKind.STRIPED }
        }
        return if (pocketedOwn) {
            RuleDecision(RuleResult.CONTINUE_TURN, next, "A legal object ball was pocketed; player retains turn.")
        } else {
            RuleDecision(RuleResult.SWITCH_TURN, next.copy(activePlayer = opponent, ballInHandFor = null), "No legal group ball pocketed; turn passes.")
        }
    }
}
