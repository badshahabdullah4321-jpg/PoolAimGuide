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

    @Test fun ignoresPlainFelt() {
        val pixels=IntArray(80*40) { 0xff168040.toInt() }
        assertTrue(LiveBallDetector.detect(80,40,pixels).isEmpty())
    }
}
