package com.poolguide.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TableDetectionStabilizerTest {
    private fun scan(detection: TableDetection?, edge: Float = 2f) =
        TableScanDiagnostics(detection, 360, 180, edge, 40, 80, 50, "GEOMETRY CANDIDATE")

    private fun candidate(left: Float = 0.1f) =
        TableDetection(left, 0.12f, left + 0.78f, 0.88f, 0.65f)

    @Test fun requiresSixConsistentFramesBeforeAccepting() {
        val stabilizer = TableDetectionStabilizer()
        repeat(5) {
            val result = stabilizer.update(scan(candidate()))
            assertNull(result.detection)
            assertEquals("VERIFYING ${it + 1}/6 • CANDIDATE", result.reason)
        }
        val accepted = stabilizer.update(scan(candidate(0.105f)))
        assertNotNull(accepted.detection)
        assertEquals("STABLE GEOMETRY CANDIDATE", accepted.reason)
    }

    @Test fun resetsWhenCandidateJumpsOrDisappears() {
        val stabilizer = TableDetectionStabilizer()
        repeat(4) { stabilizer.update(scan(candidate())) }
        val jumped = stabilizer.update(scan(candidate(0.25f)))
        assertNull(jumped.detection)
        assertEquals("VERIFYING 1/6 • CANDIDATE", jumped.reason)
        val missing = stabilizer.update(scan(null))
        assertNull(missing.detection)
        val restarted = stabilizer.update(scan(candidate(0.25f)))
        assertEquals("VERIFYING 1/6 • CANDIDATE", restarted.reason)
    }

    @Test fun smoothsEdgePercentage() {
        val stabilizer = TableDetectionStabilizer()
        val first = stabilizer.update(scan(null, 2f))
        val second = stabilizer.update(scan(null, 4f))
        assertEquals(2.6f, second.edgePercent, 0.001f)
        assertEquals(2f, first.edgePercent, 0.001f)
    }
}
