package com.poolguide.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBallDetectorTest {
    @Test fun detectsBrightCircularBallOnGreenFelt() {
        val w=100; val h=60
        val pixels=IntArray(w*h) { 0xff168040.toInt() }
        for(y in 22..37) for(x in 42..57) {
            val dx=x-50; val dy=y-30
            if(dx*dx+dy*dy<=64) pixels[y*w+x]=0xffeeeeee.toInt()
        }
        val result=LiveBallDetector.detect(w,h,pixels)
        assertTrue(result.isNotEmpty())
        assertEquals(BallKind.CUE,result.first().kind)
        assertTrue(kotlin.math.abs(result.first().centerX-0.5f)<0.06f)
    }

    @Test fun identifiesEightBallByItsCentralWhiteNumberPatch() {
        val pixels = ballImage(0xff171717.toInt())
        // White medallion with a small dark center mark approximating the printed 8.
        for (y in 27..33) for (x in 37..43) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 9) pixels[y * 80 + x] = 0xffeeeeee.toInt()
        }
        pixels[29 * 80 + 40] = 0xff171717.toInt()
        pixels[31 * 80 + 40] = 0xff171717.toInt()
        val detections = LiveBallDetector.detect(80, 60, pixels)
        assertEquals("Unexpected detections: $detections", 1, detections.size)
        val detected = detections.single()
        assertEquals(BallKind.EIGHT, detected.kind)
        assertTrue(detected.confidence >= 0.45f)
    }


    @Test fun centralWhiteGlareWithoutPrintedDarkMarkIsNotEightBall() {
        val pixels = ballImage(0xff171717.toInt())
        for (y in 27..33) for (x in 37..43) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 9) pixels[y * 80 + x] = 0xffeeeeee.toInt()
        }
        val detections = LiveBallDetector.detect(80, 60, pixels)
        assertEquals("Unexpected detections: $detections", 1, detections.size)
        assertEquals(BallKind.DARK, detections.single().kind)
    }

    @Test fun keepsAnUnmarkedDarkObjectSeparateFromTheEightBall() {
        val pixels = ballImage(0xff171717.toInt())
        assertEquals(BallKind.DARK, LiveBallDetector.detect(80, 60, pixels).single().kind)
    }

    @Test fun cueBallRemainsCueWithoutAColoredStripe() {
        val pixels = ballImage(0xffeeeeee.toInt())
        pixels[30 * 80 + 40] = 0xff252525.toInt() // small shadow/mark, not a central medallion
        val detections = LiveBallDetector.detect(80, 60, pixels)
        assertEquals("Unexpected detections: $detections", 1, detections.size)
        assertEquals(BallKind.CUE, detections.single().kind)
    }

    @Test fun distinguishesSolidAndStripedBalls() {
        val solid = ballImage(0xffd02030.toInt())
        val solidDetections = LiveBallDetector.detect(80, 60, solid)
        assertEquals("Unexpected solid detections: $solidDetections", 1, solidDetections.size)
        assertEquals(BallKind.SOLID, solidDetections.single().kind)

        val striped = ballImage(0xffd02030.toInt())
        for (y in 26..33) for (x in 32..47) {
            val dx=x-40; val dy=y-30
            if (dx*dx+dy*dy<=64) striped[y*80+x]=0xffeeeeee.toInt()
        }
        val stripeDetections = LiveBallDetector.detect(80, 60, striped)
        assertEquals("Unexpected stripe detections: $stripeDetections", 1, stripeDetections.size)
        assertEquals(BallKind.STRIPED, stripeDetections.single().kind)
    }

    @Test fun detectsGreenSolidAgainstGreenFeltWhenItsShadeDiffers() {
        val w = 80
        val h = 60
        val pixels = IntArray(w * h) { 0xff168040.toInt() }
        for (y in 22..38) for (x in 32..48) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 64) pixels[y * w + x] = 0xff39b54a.toInt()
        }
        val result = LiveBallDetector.detect(w, h, pixels)
        assertEquals(1, result.size)
        assertEquals(BallKind.SOLID, result.single().kind)
    }

    @Test fun detectsBlackEightBallOnDimGreenFeltWithoutMergingTheCloth() {
        val w = 80
        val h = 60
        val pixels = IntArray(w * h) { 0xff16351f.toInt() }
        for (y in 22..38) for (x in 32..48) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 64) pixels[y * w + x] = 0xff171717.toInt()
        }
        for (y in 27..33) for (x in 37..43) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 9) pixels[y * w + x] = 0xffeeeeee.toInt()
        }
        pixels[29 * w + 40] = 0xff171717.toInt()
        pixels[31 * w + 40] = 0xff171717.toInt()

        val result = LiveBallDetector.detect(w, h, pixels)
        assertEquals(1, result.size)
        assertEquals(BallKind.EIGHT, result.single().kind)
    }

    @Test fun ignoresPlainFelt() {
        val pixels=IntArray(80*40) { 0xff168040.toInt() }
        assertTrue(LiveBallDetector.detect(80,40,pixels).isEmpty())
    }

    @Test fun separatesTwoTouchingBallsFromOneConnectedForegroundComponent() {
        val w = 100
        val h = 60
        val pixels = IntArray(w * h) { 0xff168040.toInt() }
        for (centerX in listOf(40, 56)) {
            for (y in 22..38) for (x in centerX - 8..centerX + 8) {
                val dx = x - centerX
                val dy = y - 30
                if (dx * dx + dy * dy <= 64) pixels[y * w + x] = 0xffd02030.toInt()
            }
        }
        val result = LiveBallDetector.detect(w, h, pixels)
        assertEquals(2, result.size)
        val centers = result.map { it.centerX * w }.sorted()
        assertTrue(kotlin.math.abs(centers[0] - 40f) < 3f)
        assertTrue(kotlin.math.abs(centers[1] - 56f) < 3f)
        assertTrue(result.all { it.kind == BallKind.SOLID })
    }

    @Test fun detectsAllFifteenBallsInATightlyPackedRack() {
        val w = 160
        val h = 120
        val pixels = IntArray(w * h) { 0xff168040.toInt() }
        val colors = listOf(
            0xffd02030.toInt(), 0xffe6c52a.toInt(), 0xff2455d6.toInt(),
            0xffe87922.toInt(), 0xff7a3db8.toInt(), 0xff39b54a.toInt()
        )
        val expectedCenters = mutableListOf<Pair<Int, Int>>()
        for (row in 0 until 5) {
            for (column in 0..row) {
                val centerX = 80 + (column * 16) - (row * 8)
                val centerY = 25 + row * 14
                expectedCenters += centerX to centerY
                val color = colors[(row * 5 + column) % colors.size]
                for (y in centerY - 8..centerY + 8) for (x in centerX - 8..centerX + 8) {
                    val dx = x - centerX
                    val dy = y - centerY
                    if (dx * dx + dy * dy <= 64) pixels[y * w + x] = color
                }
            }
        }
        val detections = LiveBallDetector.detect(w, h, pixels)
        assertEquals("Rack detections: $detections", 15, detections.size)
        expectedCenters.forEach { (expectedX, expectedY) ->
            assertTrue(
                "Missing rack ball near ($expectedX,$expectedY): $detections",
                detections.any {
                    kotlin.math.hypot(
                        it.centerX * w - expectedX,
                        it.centerY * h - expectedY
                    ) < 3.5f
                }
            )
        }
    }

    @Test fun doesNotPromoteDarkBallWithOnlyOneNumberMarkStrokeToEight() {
        val pixels = ballImage(0xff171717.toInt())
        for (y in 27..33) for (x in 37..43) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 9) pixels[y * 80 + x] = 0xffeeeeee.toInt()
        }
        pixels[29 * 80 + 40] = 0xff171717.toInt()
        val detections = LiveBallDetector.detect(80, 60, pixels)
        assertEquals(1, detections.size)
        assertEquals(BallKind.DARK, detections.single().kind)
    }

    @Test fun cueBallWithSmallGreyLogoIsStillCue() {
        val pixels = ballImage(0xffeeeeee.toInt())
        pixels[30 * 80 + 40] = 0xff555555.toInt()
        pixels[29 * 80 + 40] = 0xff777777.toInt()
        val detections = LiveBallDetector.detect(80, 60, pixels)
        assertEquals(1, detections.size)
        assertEquals(BallKind.CUE, detections.single().kind)
    }

    @Test fun whiteStripeAcrossRedBallIsNotCue() {
        val pixels = ballImage(0xffd02030.toInt())
        for (y in 27..33) for (x in 32..48) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 64) pixels[y * 80 + x] = 0xffeeeeee.toInt()
        }
        val detections = LiveBallDetector.detect(80, 60, pixels)
        assertEquals(1, detections.size)
        assertEquals(BallKind.STRIPED, detections.single().kind)
    }

    @Test fun dimNeutralWhiteBallCanStillBeClassifiedAsCue() {
        val w = 80
        val h = 60
        val pixels = IntArray(w * h) { 0xff16351f.toInt() }
        for (y in 22..38) for (x in 32..48) {
            val dx = x - 40
            val dy = y - 30
            if (dx * dx + dy * dy <= 64) pixels[y * w + x] = 0xffb8b8b8.toInt()
        }
        val detections = LiveBallDetector.detect(w, h, pixels)
        assertEquals(1, detections.size)
        assertEquals(BallKind.CUE, detections.single().kind)
    }

    private fun ballImage(color: Int): IntArray {
        val pixels = IntArray(80*60) { 0xff168040.toInt() }
        for (y in 22..38) for (x in 32..48) {
            val dx=x-40; val dy=y-30
            if (dx*dx+dy*dy<=64) pixels[y*80+x]=color
        }
        return pixels
    }
}
