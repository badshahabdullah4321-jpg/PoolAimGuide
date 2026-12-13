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

    @Test fun cueOutsideTableProducesNoGuides() {
        val cue = ShotPoint(-5.0, 50.0)
        val lines = ShotPlanner.plan(
            cue, listOf(ShotPoint(55.0, 50.0)), listOf(cue, ShotPoint(55.0, 50.0)),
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
        val cueApproachLines = lines.filter {
            kotlin.math.abs(it.x1 - cue.x.toFloat()) < 0.01f &&
                kotlin.math.abs(it.y1 - cue.y.toFloat()) < 0.01f
        }
        assertTrue(cueApproachLines.all {
            distanceToSegment(
                blocker,
                ShotPoint(it.x1.toDouble(), it.y1.toDouble()),
                ShotPoint(it.x2.toDouble(), it.y2.toDouble())
            ) >= 5.4
        })
    }

    @Test fun plannerCapsDisplayedAlternatives() {
        val cue = ShotPoint(15.0, 30.0)
        val targets = listOf(
            ShotPoint(30.0, 30.0), ShotPoint(35.0, 10.0), ShotPoint(35.0, 50.0),
            ShotPoint(50.0, 15.0), ShotPoint(50.0, 45.0), ShotPoint(65.0, 25.0),
            ShotPoint(65.0, 35.0), ShotPoint(80.0, 15.0), ShotPoint(80.0, 45.0)
        )
        val lines = ShotPlanner.plan(
            cue, targets, listOf(cue) + targets,
            0.0, 0.0, 100.0, 60.0, 2.0, intArrayOf(1, 2, 3, 4)
        )
        assertTrue("Overlay should not become a wall of lines", lines.size <= 18)
    }

    private fun distanceToSegment(p: ShotPoint, a: ShotPoint, b: ShotPoint): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val denominator = dx * dx + dy * dy
        if (denominator == 0.0) return kotlin.math.hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / denominator).coerceIn(0.0, 1.0)
        return kotlin.math.hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }
}
