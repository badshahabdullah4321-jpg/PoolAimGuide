package com.poolguide.app.vision

import org.junit.Assert.assertTrue
import org.junit.Test

class ShotPlannerTest {
    @Test fun producesDirectGuidesForClearShot() {
        val cue = ShotPoint(20.0, 50.0)
        val target = ShotPoint(55.0, 50.0)
        val lines = ShotPlanner.plan(
            cue, listOf(target), listOf(cue, target),
            0.0, 0.0, 100.0, 60.0, 3.0, intArrayOf(0xff00ffff.toInt())
        )
        assertTrue("A clear table should produce at least a cue and object guide", lines.size >= 2)
        assertTrue(lines.all { it.x1.isFinite() && it.y1.isFinite() && it.x2.isFinite() && it.y2.isFinite() })
    }

    @Test fun emptyTargetsProduceNoGuides() {
        val cue = ShotPoint(20.0, 50.0)
        val lines = ShotPlanner.plan(
            cue, emptyList(), listOf(cue),
            0.0, 0.0, 100.0, 60.0, 3.0, intArrayOf(1)
        )
        assertTrue(lines.isEmpty())
    }

    @Test fun invalidTableProducesNoGuides() {
        val cue = ShotPoint(20.0, 50.0)
        val lines = ShotPlanner.plan(
            cue, listOf(ShotPoint(55.0, 50.0)), listOf(cue),
            10.0, 10.0, 10.0, 60.0, 3.0, intArrayOf(1)
        )
        assertTrue(lines.isEmpty())
    }

    @Test fun nonFiniteCoordinatesProduceNoGuides() {
        val cue = ShotPoint(Double.NaN, 50.0)
        val lines = ShotPlanner.plan(
            cue, listOf(ShotPoint(55.0, 50.0)), listOf(cue),
            0.0, 0.0, 100.0, 60.0, 3.0, intArrayOf(1)
        )
        assertTrue(lines.isEmpty())
    }

    @Test fun outOfTableTargetsProduceNoGuides() {
        val cue = ShotPoint(20.0, 50.0)
        val lines = ShotPlanner.plan(
            cue, listOf(ShotPoint(150.0, 50.0)), listOf(cue),
            0.0, 0.0, 100.0, 60.0, 3.0, intArrayOf(1)
        )
        assertTrue(lines.isEmpty())
    }

    @Test fun blockedCuePathDoesNotProduceDirectGuide() {
        val cue = ShotPoint(20.0, 50.0)
        val target = ShotPoint(65.0, 50.0)
        val blocker = ShotPoint(42.0, 50.0)
        val lines = ShotPlanner.plan(
            cue, listOf(target), listOf(cue, target, blocker),
            0.0, 0.0, 100.0, 60.0, 3.0, intArrayOf(1)
        )
        assertTrue(lines.none { it.x1 == cue.x.toFloat() && it.x2 == target.x.toFloat() })
    }
}
