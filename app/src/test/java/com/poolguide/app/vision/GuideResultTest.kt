package com.poolguide.app.vision
import org.junit.Assert.assertEquals
import org.junit.Test
class GuideResultTest { @Test fun emptyResultHasNoGuides(){ val r=GuideResult(); assertEquals(0,r.lines.size); assertEquals(0,r.detectedBalls) } }
