package com.poolguide.app.capture

import org.junit.Assert.*
import org.junit.Test

class PoolGameRulesTest {
    @Test fun assignsGroupsAfterFirstLegalPocketOnOpenTable() {
        val result = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(firstContact = BallKind.SOLID, pocketed = listOf(BallKind.SOLID))
        )
        assertEquals(TableGroup.SOLIDS, result.nextState.groups[0])
        assertEquals(TableGroup.STRIPES, result.nextState.groups[1])
        assertEquals(RuleResult.CONTINUE_TURN, result.result)
    }


    @Test fun decrementsEveryPocketedBallOfSameGroup() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 3)
        val result = PoolGameRules.evaluate(
            state,
            ShotFacts(firstContact = BallKind.SOLID, pocketed = listOf(BallKind.SOLID, BallKind.SOLID))
        )
        assertEquals(1, result.nextState.remainingSolids)
    }



    @Test fun bothGroupsPocketedOnOpenTableRequireExplicitGroupChoice() {
        val result = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(
                firstContact = BallKind.SOLID,
                pocketed = listOf(BallKind.SOLID, BallKind.STRIPED)
            )
        )
        assertEquals(RuleResult.NEEDS_CALL, result.result)
        assertTrue(result.nextState.groups.isEmpty())
    }

    @Test fun explicitGroupChoiceIsHonouredWhenBothGroupsArePocketed() {
        val result = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(
                firstContact = BallKind.SOLID,
                pocketed = listOf(BallKind.SOLID, BallKind.STRIPED),
                groupChoice = TableGroup.STRIPES
            )
        )
        assertEquals(TableGroup.STRIPES, result.nextState.groups[0])
        assertEquals(TableGroup.SOLIDS, result.nextState.groups[1])
    }

    @Test fun groupChoiceCannotSelectAGroupThatWasNotPocketed() {
        val result = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(
                firstContact = BallKind.SOLID,
                pocketed = listOf(BallKind.SOLID),
                groupChoice = TableGroup.STRIPES
            )
        )
        assertEquals(RuleResult.NEEDS_CALL, result.result)
    }

    @Test fun noRailAndNoPocketAfterFirstContactIsFoulWithBallInHand() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES))
        val result = PoolGameRules.evaluate(
            state,
            ShotFacts(firstContact = BallKind.SOLID, railContactsAfterFirst = 0)
        )
        assertEquals(RuleResult.FOUL, result.result)
        assertEquals(1, result.nextState.activePlayer)
        assertEquals(1, result.nextState.ballInHandFor)
    }

    @Test fun legalBreakNeedsFourRailsOrPocketedBall() {
        val illegal = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(firstContact = BallKind.SOLID, isBreak = true, railContactsAfterFirst = 3)
        )
        assertEquals(RuleResult.FOUL, illegal.result)

        val legal = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(firstContact = BallKind.SOLID, isBreak = true, railContactsAfterFirst = 4)
        )
        assertEquals(RuleResult.NEEDS_CALL, legal.result)
    }

    @Test fun eightBallOnBreakRequiresHouseRuleDecisionRatherThanAssumedLoss() {
        val result = PoolGameRules.evaluate(
            GameState(),
            ShotFacts(firstContact = BallKind.SOLID, isBreak = true, eightPocketed = true)
        )
        assertEquals(RuleResult.NEEDS_CALL, result.result)
        assertFalse(result.nextState.gameOver)
    }

    @Test fun wrongFirstContactIsFoulAndSwitchesTurn() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES))
        val result = PoolGameRules.evaluate(state, ShotFacts(firstContact = BallKind.STRIPED))
        assertEquals(RuleResult.FOUL, result.result)
        assertEquals(1, result.nextState.activePlayer)
        assertTrue(result.foul)
    }

    @Test fun scratchIsFoul() {
        val result = PoolGameRules.evaluate(GameState(), ShotFacts(firstContact = BallKind.SOLID, cueScratch = true))
        assertEquals(RuleResult.FOUL, result.result)
        assertEquals(1, result.nextState.activePlayer)
    }

    @Test fun eightBallBeforeGroupClearIsLoss() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 2)
        val result = PoolGameRules.evaluate(state, ShotFacts(firstContact = BallKind.SOLID, eightPocketed = true, calledPocketMatched = true))
        assertEquals(RuleResult.LOSS, result.result)
        assertTrue(result.nextState.gameOver)
    }

    @Test fun calledEightBallAfterClearingGroupWins() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 0)
        val result = PoolGameRules.evaluate(state, ShotFacts(firstContact = BallKind.EIGHT, eightPocketed = true, calledPocketMatched = true))
        assertEquals(RuleResult.WIN, result.result)
    }


    @Test fun scratchingWhilePocketingEightLosesImmediately() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 0)
        val result = PoolGameRules.evaluate(
            state,
            ShotFacts(firstContact = BallKind.EIGHT, eightPocketed = true, cueScratch = true, calledPocketMatched = true)
        )
        assertEquals(RuleResult.LOSS, result.result)
    }

    @Test fun unknownCalledPocketDoesNotGuessEightBallResult() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 0)
        val result = PoolGameRules.evaluate(
            state,
            ShotFacts(firstContact = BallKind.EIGHT, eightPocketed = true, calledPocketMatched = null)
        )
        assertEquals(RuleResult.NEEDS_CALL, result.result)
        assertFalse(result.nextState.gameOver)
    }


    @Test fun prematureEightBallIsLossEvenIfPocketCallWasNotObserved() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 1)
        val result = PoolGameRules.evaluate(
            state,
            ShotFacts(firstContact = BallKind.SOLID, eightPocketed = true, calledPocketMatched = null)
        )
        assertEquals(RuleResult.LOSS, result.result)
    }

    @Test fun wrongCalledPocketLosesEightBallGame() {
        val state = GameState(groups = mapOf(0 to TableGroup.SOLIDS, 1 to TableGroup.STRIPES), remainingSolids = 0)
        val result = PoolGameRules.evaluate(state, ShotFacts(firstContact = BallKind.EIGHT, eightPocketed = true, calledPocketMatched = false))
        assertEquals(RuleResult.LOSS, result.result)
    }
}
