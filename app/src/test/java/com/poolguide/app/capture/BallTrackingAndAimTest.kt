package com.poolguide.app.capture

import org.junit.Assert.*
import org.junit.Test

class BallTrackingAndAimTest {
    @Test fun trackerKeepsIdentityAcrossSmallMovement() {
        val tracker = BallTracker()
        val first = BallCandidate(0.30f, 0.40f, 0.02f, 0.9f, BallKind.CUE)
        val second = first.copy(centerX = 0.315f, centerY = 0.405f)
        val id1 = tracker.update(listOf(first)).single().id
        val id2 = tracker.update(listOf(second)).single().id
        assertEquals(id1, id2)
        assertTrue(tracker.update(emptyList()).isEmpty())
    }


    @Test fun trackerUsesGlobalMatchingWhenOneTrackHasTwoNearbyCandidates() {
        val tracker = BallTracker(maxDistance = 0.075f, smoothing = 0f)
        val cue = BallCandidate(0.40f, 0.50f, 0.02f, 0.95f, BallKind.CUE)
        val objectBall = BallCandidate(0.46f, 0.50f, 0.02f, 0.95f, BallKind.SOLID)
        val initial = tracker.update(listOf(cue, objectBall))
        val cueId = initial.first { it.ball.kind == BallKind.CUE }.id
        val objectId = initial.first { it.ball.kind == BallKind.SOLID }.id

        // The cue at 0.40 is close to both detections; the object at 0.46
        // can only match the 0.43 detection inside the association radius.
        val next = tracker.update(listOf(
            BallCandidate(0.43f, 0.50f, 0.02f, 0.95f, BallKind.SOLID),
            BallCandidate(0.35f, 0.50f, 0.02f, 0.95f, BallKind.CUE)
        ))
        assertEquals(cueId, next.single { it.ball.kind == BallKind.CUE }.id)
        assertEquals(objectId, next.single { it.ball.kind == BallKind.SOLID }.id)
    }


    @Test fun trackerMatchesConstrainedNeighbourBeforeFlexibleTrack() {
        val tracker = BallTracker(maxDistance = 0.075f, smoothing = 0f)
        val left = BallCandidate(0.40f, 0.50f, 0.02f, 0.95f, BallKind.SOLID)
        val right = BallCandidate(0.46f, 0.50f, 0.02f, 0.95f, BallKind.SOLID)
        val initial = tracker.update(listOf(left, right))
        val leftId = initial.minBy { it.ball.centerX }.id
        val rightId = initial.maxBy { it.ball.centerX }.id

        val next = tracker.update(listOf(
            BallCandidate(0.43f, 0.50f, 0.02f, 0.95f, BallKind.SOLID),
            BallCandidate(0.35f, 0.50f, 0.02f, 0.95f, BallKind.SOLID)
        ))
        assertEquals(leftId, next.single { it.ball.centerX == 0.35f }.id)
        assertEquals(rightId, next.single { it.ball.centerX == 0.43f }.id)
    }

    @Test fun trackerNeverTransfersCueIdentityToAnObjectBall() {
        val tracker = BallTracker(smoothing = 0f)
        val cueId = tracker.update(listOf(
            BallCandidate(0.4f, 0.5f, 0.02f, 0.95f, BallKind.CUE)
        )).single().id
        val objectTrack = tracker.update(listOf(
            BallCandidate(0.405f, 0.5f, 0.02f, 0.95f, BallKind.SOLID)
        )).single()
        assertNotEquals(cueId, objectTrack.id)
    }

    @Test fun trackerKeepsCueIdentityAcrossTwoBriefUnknownFramesOnly() {
        val tracker = BallTracker(smoothing = 0f)
        val cue = BallCandidate(0.40f, 0.50f, 0.02f, 0.95f, BallKind.CUE)
        val id = tracker.update(listOf(cue)).single().id

        val firstUnknown = tracker.update(listOf(cue.copy(kind = BallKind.UNKNOWN))).single()
        assertEquals(id, firstUnknown.id)
        assertEquals(BallKind.CUE, firstUnknown.ball.kind)

        val secondUnknown = tracker.update(listOf(cue.copy(kind = BallKind.UNKNOWN))).single()
        assertEquals(id, secondUnknown.id)
        assertEquals(BallKind.CUE, secondUnknown.ball.kind)

        val thirdUnknown = tracker.update(listOf(cue.copy(kind = BallKind.UNKNOWN))).single()
        assertEquals(id, thirdUnknown.id)
        assertEquals(BallKind.UNKNOWN, thirdUnknown.ball.kind)
    }

    @Test fun trackerKeepsEightBallIdentityAcrossBriefDarkOnlyFrames() {
        val tracker = BallTracker(smoothing = 0f)
        val eight = BallCandidate(0.60f, 0.50f, 0.02f, 0.92f, BallKind.EIGHT)
        val id = tracker.update(listOf(eight)).single().id

        val firstDark = tracker.update(listOf(eight.copy(kind = BallKind.DARK))).single()
        assertEquals(id, firstDark.id)
        assertEquals(BallKind.EIGHT, firstDark.ball.kind)

        val secondDark = tracker.update(listOf(eight.copy(kind = BallKind.DARK))).single()
        assertEquals(id, secondDark.id)
        assertEquals(BallKind.EIGHT, secondDark.ball.kind)

        val thirdDark = tracker.update(listOf(eight.copy(kind = BallKind.DARK))).single()
        assertEquals(id, thirdDark.id)
        assertEquals(BallKind.DARK, thirdDark.ball.kind)
    }

    @Test fun plannerCreatesGhostBallAndPocketPath() {
        val balls = listOf(
            BallCandidate(0.20f, 0.50f, 0.025f, 0.95f, BallKind.CUE),
            BallCandidate(0.55f, 0.50f, 0.025f, 0.90f, BallKind.COLORED)
        )
        val guide = AimPlanner.plan(balls, 960f, 480f)
        assertNotNull(guide)
        assertTrue(kotlin.math.hypot(guide!!.ghostX - guide.objectX, guide.ghostY - guide.objectY) > 0.01f)
        assertTrue(guide.pocketX in 0f..1f && guide.pocketY in 0f..1f)
        assertTrue(guide.shotType == "DIRECT" || guide.shotType == "BANK")
    }

    @Test fun plannerWaitsWhenCueBallIsNotIdentified() {
        val balls = listOf(BallCandidate(0.4f,0.5f,0.02f,0.9f,BallKind.COLORED))
        assertNull(AimPlanner.plan(balls, 900f, 450f))
    }

    @Test fun reflectedPocketGeometryFindsOneCushionContact() {
        val contact = AimPlanner.bankContact(
            objectX = 40f, objectY = 30f,
            pocketX = 80f, pocketY = 80f,
            width = 100f, height = 100f,
            railName = "LEFT"
        )
        assertNotNull(contact)
        assertEquals(0f, contact!!.first, 0.001f)
        assertEquals(46.6667f, contact.second, 0.01f)
    }

    @Test fun rejectsUnknownBankRail() {
        assertNull(AimPlanner.bankContact(40f, 30f, 80f, 80f, 100f, 100f, "UNKNOWN"))
    }

    @Test fun calculatesTwoCushionPathInPhysicalTableCoordinates() {
        val path = AimPlanner.twoRailContactForTest(
            50f, 50f, 20f, 80f, 100f, 100f, "RIGHT", "BOTTOM"
        )
        assertNotNull(path)
        assertEquals(100f, path!!.first.first, 0.01f)
        assertEquals(76.923f, path.first.second, 0.05f)
        assertEquals(57.142f, path.second.first, 0.05f)
        assertEquals(100f, path.second.second, 0.01f)
    }


    @Test fun calculatesThreeCushionPathAcrossMirroredTiles() {
        val path = AimPlanner.threeRailContactForTest(
            50f, 50f, 20f, 80f, 100f, 100f,
            listOf("RIGHT", "BOTTOM", "LEFT")
        )
        assertNotNull(path)
        assertEquals(3, path!!.size)
        assertEquals(100f, path[0].first, 0.02f)
        assertEquals(70.588f, path[0].second, 0.05f)
        assertEquals(28.571f, path[1].first, 0.05f)
        assertEquals(100f, path[1].second, 0.02f)
        assertEquals(0f, path[2].first, 0.02f)
        assertEquals(88.235f, path[2].second, 0.05f)
    }


    @Test fun calculatesFourCushionPathAcrossUnfoldedTableTiles() {
        val path = AimPlanner.fourRailContactForTest(
            50f, 50f, 20f, 80f, 100f, 100f,
            listOf("BOTTOM", "RIGHT", "TOP", "LEFT")
        )
        assertNotNull(path)
        assertEquals(4, path!!.size)
        assertEquals(86.9565f, path[0].first, 0.05f)
        assertEquals(100f, path[0].second, 0.02f)
        assertEquals(100f, path[1].first, 0.02f)
        assertEquals(82.3529f, path[1].second, 0.05f)
        assertEquals(39.1304f, path[2].first, 0.05f)
        assertEquals(0f, path[2].second, 0.02f)
        assertEquals(0f, path[3].first, 0.02f)
        assertEquals(52.9412f, path[3].second, 0.05f)
    }

    @Test fun rejectsThreeCushionSequenceThatDoesNotMatchUnfoldedPath() {
        assertNull(AimPlanner.threeRailContactForTest(
            50f, 50f, 20f, 80f, 100f, 100f,
            listOf("RIGHT", "RIGHT", "RIGHT")
        ))
    }

    @Test fun rejectsTwoRailsOnSameAxis() {
        assertNull(AimPlanner.twoRailContactForTest(50f,50f,20f,80f,100f,100f,"LEFT","RIGHT"))
    }

    @Test fun refusesUncertainCueAndUnknownTarget() {
        val noCue = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.UNKNOWN),
            BallCandidate(0.55f,0.5f,0.025f,0.95f,BallKind.SOLID)
        )
        assertNull(AimPlanner.plan(noCue, 960f, 480f))
        val weakCue = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.40f,BallKind.CUE),
            BallCandidate(0.55f,0.5f,0.025f,0.95f,BallKind.SOLID)
        )
        assertNull(AimPlanner.plan(weakCue, 960f, 480f))
    }

    @Test fun doesNotRecommendEightBallWhileOtherBallsRemain() {
        val balls = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.5f,0.8f,0.025f,0.95f,BallKind.EIGHT),
            BallCandidate(0.7f,0.5f,0.025f,0.95f,BallKind.STRIPED)
        )
        val guide = AimPlanner.plan(balls, 960f, 480f)
        assertNotNull(guide)
        assertEquals(0.7f, guide!!.objectX, 0.001f)
    }

    @Test fun darkBallIsNotRecommendedWhileOtherObjectsRemain() {
        val balls = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.5f,0.8f,0.025f,0.95f,BallKind.DARK),
            BallCandidate(0.7f,0.5f,0.025f,0.95f,BallKind.STRIPED)
        )
        val guide = AimPlanner.plan(balls, 960f, 480f)
        assertNotNull(guide)
        assertEquals(0.7f, guide!!.objectX, 0.001f)
    }

    @Test fun assignedGroupFiltersOppositeGroupTargets() {
        val balls = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.5f,0.3f,0.025f,0.95f,BallKind.SOLID),
            BallCandidate(0.7f,0.6f,0.025f,0.95f,BallKind.STRIPED)
        )
        val solidsGuide = AimPlanner.plan(balls, 960f, 480f, PlayerGroup.SOLIDS)
        val stripesGuide = AimPlanner.plan(balls, 960f, 480f, PlayerGroup.STRIPES)
        assertNotNull(solidsGuide)
        assertNotNull(stripesGuide)
        assertEquals(0.5f, solidsGuide!!.objectX, 0.001f)
        assertEquals(0.7f, stripesGuide!!.objectX, 0.001f)
    }

    @Test fun assignedGroupDoesNotSkipAmbiguousColoredBallToEightBall() {
        val balls = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.5f,0.3f,0.025f,0.95f,BallKind.COLORED),
            BallCandidate(0.7f,0.6f,0.025f,0.95f,BallKind.DARK)
        )
        assertNull(AimPlanner.plan(balls, 960f, 480f, PlayerGroup.SOLIDS))
    }


    @Test fun refusesAmbiguousCueBallIdentity() {
        val balls = listOf(
            BallCandidate(0.20f,0.5f,0.025f,0.94f,BallKind.CUE),
            BallCandidate(0.80f,0.5f,0.025f,0.90f,BallKind.CUE),
            BallCandidate(0.50f,0.5f,0.025f,0.95f,BallKind.SOLID)
        )
        assertNull(AimPlanner.plan(balls, 960f, 480f))
    }



    @Test fun unresolvedDarkObjectBlocksEightBallOnlyRecommendation() {
        val balls = listOf(
            BallCandidate(0.2f, 0.5f, 0.025f, 0.95f, BallKind.CUE),
            BallCandidate(0.5f, 0.5f, 0.025f, 0.95f, BallKind.EIGHT),
            BallCandidate(0.75f, 0.5f, 0.025f, 0.95f, BallKind.DARK)
        )
        assertNull(AimPlanner.plan(balls, 960f, 480f, PlayerGroup.OPEN))
    }

    @Test fun assignedPlayerCannotSkipOpponentBallsToPlayEightBall() {
        val balls = listOf(
            BallCandidate(0.2f, 0.5f, 0.025f, 0.95f, BallKind.CUE),
            BallCandidate(0.5f, 0.5f, 0.025f, 0.95f, BallKind.EIGHT),
            BallCandidate(0.7f, 0.5f, 0.025f, 0.95f, BallKind.STRIPED)
        )
        assertNull(AimPlanner.plan(balls, 960f, 480f, PlayerGroup.SOLIDS))
    }

    @Test fun genericDarkBallIsNeverPromotedToEightBall() {
        val balls = listOf(
            BallCandidate(0.20f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.50f,0.5f,0.025f,0.95f,BallKind.DARK)
        )
        assertNull(AimPlanner.plan(balls, 960f, 480f))
    }

    @Test fun canRecommendEightBallWhenItIsTheOnlyObjectBall() {
        val balls = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.55f,0.5f,0.025f,0.95f,BallKind.EIGHT)
        )
        assertNotNull(AimPlanner.plan(balls, 960f, 480f))
        val darkOnly = listOf(
            BallCandidate(0.2f,0.5f,0.025f,0.95f,BallKind.CUE),
            BallCandidate(0.55f,0.5f,0.025f,0.95f,BallKind.DARK)
        )
        assertNull(AimPlanner.plan(darkOnly, 960f, 480f))
    }
}
