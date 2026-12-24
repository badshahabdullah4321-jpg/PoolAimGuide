package com.poolguide.app.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolStrategyTest {
    private val cue = ShotPoint(10.0, 30.0)
    private val pockets = listOf(ShotPoint(90.0, 30.0))
    private val balls = listOf(
        StrategyBall(ShotPoint(40.0, 30.0), BallGroup.SOLID),
        StrategyBall(ShotPoint(60.0, 30.0), BallGroup.STRIPED),
        StrategyBall(ShotPoint(75.0, 45.0), BallGroup.EIGHT)
    )

    @Test fun openTableAllowsBothGroupsButNotEight() {
        val advice = PoolStrategy.advise(balls, PoolGameState(tableOpen = true), cue, pockets)
        assertEquals(2, advice.legalTargets.size)
        assertFalse(advice.eightBallLegal)
    }

    @Test fun assignedPlayerTargetsOnlyOwnGroupUntilCleared() {
        val state = PoolGameState(currentPlayerGroup = PlayerGroup.SOLID, ownGroupRemaining = 2, tableOpen = false)
        val advice = PoolStrategy.advise(balls, state, cue, pockets)
        assertEquals(listOf(BallGroup.SOLID), advice.legalTargets.map { it.group })
        assertFalse(advice.eightBallLegal)
    }

    @Test fun eightBallBecomesLegalOnlyWhenStateSaysSo() {
        val state = PoolGameState(currentPlayerGroup = PlayerGroup.SOLID, ownGroupRemaining = 0, tableOpen = false)
        val advice = PoolStrategy.advise(balls, state, cue, pockets)
        assertTrue(advice.eightBallLegal)
        assertEquals(listOf(BallGroup.EIGHT), advice.legalTargets.map { it.group })
    }

    @Test fun unknownGroupDoesNotGuessLegalTargets() {
        val state = PoolGameState(currentPlayerGroup = null, ownGroupRemaining = null, tableOpen = false)
        val advice = PoolStrategy.advise(balls, state, cue, pockets)
        assertTrue(advice.legalTargets.isEmpty())
        assertTrue(advice.status.contains("unknown"))
    }
}
