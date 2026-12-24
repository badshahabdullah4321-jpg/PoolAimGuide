package com.poolguide.app.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CueStickTrackerTest {
    @Test fun requiresThreeConsistentFrames() {
        val tracker = CueStickTracker()
        val line = GuideLine(100f, 100f, 220f, 120f, android.graphics.Color.WHITE)
        assertNull(tracker.update(line, 1000L))
        assertNull(tracker.update(line, 1033L))
        val stable = tracker.update(line, 1066L)
        assertEquals(100f, stable!!.x1, 0.01f)
        assertEquals(220f, stable.x2, 0.01f)
    }

    @Test fun rejectsSuddenDirectionChange() {
        val tracker = CueStickTracker()
        val first = GuideLine(100f, 100f, 220f, 100f, android.graphics.Color.WHITE)
        val changed = GuideLine(100f, 100f, 100f, 220f, android.graphics.Color.WHITE)
        tracker.update(first, 1000L)
        tracker.update(first, 1033L)
        assertNull(tracker.update(changed, 1066L))
    }

    @Test fun missingCueStickDoesNotReuseStaleLine() {
        val tracker = CueStickTracker()
        val line = GuideLine(100f, 100f, 220f, 100f, android.graphics.Color.WHITE)
        tracker.update(line, 1000L)
        tracker.update(line, 1033L)
        assertNull(tracker.update(null, 1066L))
        assertNull(tracker.update(line, 1099L))
    }

    @Test fun expiredGapStartsNewConfirmation() {
        val tracker = CueStickTracker()
        val line = GuideLine(100f, 100f, 220f, 100f, android.graphics.Color.WHITE)
        tracker.update(line, 1000L)
        tracker.update(line, 1033L)
        assertNull(tracker.update(line, 1300L))
    }
}
