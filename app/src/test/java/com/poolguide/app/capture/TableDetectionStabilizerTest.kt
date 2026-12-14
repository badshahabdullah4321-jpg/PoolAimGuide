package com.poolguide.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TableDetectionStabilizerTest {
    private fun scan(detection: TableDetection?, edge: Float = 2f) =
        TableScanDiagnostics(detection, 360, 180, edge, 40, 80, 50, "GEOMETRY CANDIDATE")

    private fun candidate(left: Float = 0.1f, top: Float = 0.12f) =
        TableDetection(left, top, left + 0.78f, top + 0.76f, 0.65f)

    @Test fun requiresSixCandidatesBeforeAccepting() {
        val stabilizer = TableDetectionStabilizer()
        repeat(5) {
            val result = stabilizer.update(scan(candidate()))
            assertNull(result.detection)
            assertEquals("VERIFYING ${it + 1}/6 • CANDIDATE", result.reason)
        }
        val accepted = stabilizer.update(scan(candidate(0.105f, 0.125f)))
        assertNotNull(accepted.detection)
        assertEquals("STABLE GEOMETRY CANDIDATE", accepted.reason)
    }

    @Test fun toleratesSmallFrameToFrameJitter() {
        val stabilizer = TableDetectionStabilizer()
        val offsets = listOf(0.000f, 0.012f, -0.009f, 0.018f, -0.014f, 0.006f, 0.021f)
        var result: TableScanDiagnostics? = null
        offsets.forEach { result = stabilizer.update(scan(candidate(0.1f + it, 0.12f + it))) }
        assertNotNull(result?.detection)
        assertEquals("STABLE GEOMETRY CANDIDATE", result?.reason)
    }

    @Test fun isolatedWrongRectangleDoesNotResetConsensus() {
        val stabilizer = TableDetectionStabilizer()
        repeat(4) { stabilizer.update(scan(candidate())) }
        val outlier = stabilizer.update(scan(candidate(0.35f, 0.3f)))
        assertNull(outlier.detection)
        assertEquals("VERIFYING 4/6 • CANDIDATE", outlier.reason)
        val recovered = stabilizer.update(scan(candidate(0.102f)))
        assertNull(recovered.detection)
        val accepted = stabilizer.update(scan(candidate(0.098f)))
        assertNotNull(accepted.detection)
        assertEquals("STABLE GEOMETRY CANDIDATE", accepted.reason)
    }

    @Test fun keepsStableLockThroughTransientMissesAndNoisyCandidates() {
        val stabilizer = TableDetectionStabilizer()
        repeat(6) { stabilizer.update(scan(candidate())) }
        val locked = stabilizer.update(scan(candidate())) .detection
        assertNotNull(locked)

        val firstMiss = stabilizer.update(scan(null))
        assertEquals("STABLE GEOMETRY CANDIDATE", firstMiss.reason)
        assertEquals(locked, firstMiss.detection)
        val secondMiss = stabilizer.update(scan(null))
        assertEquals("STABLE GEOMETRY CANDIDATE", secondMiss.reason)
        assertEquals(locked, secondMiss.detection)

        val noisy = stabilizer.update(scan(candidate(0.32f, 0.28f)))
        assertEquals("STABLE GEOMETRY CANDIDATE", noisy.reason)
        assertEquals(locked, noisy.detection)
    }

    @Test fun releasesLockOnlyAfterThreeConsecutiveMissingScans() {
        val stabilizer = TableDetectionStabilizer()
        repeat(6) { stabilizer.update(scan(candidate())) }
        assertNotNull(stabilizer.update(scan(candidate())).detection)

        repeat(2) {
            val held = stabilizer.update(scan(null))
            assertNotNull(held.detection)
            assertEquals("STABLE GEOMETRY CANDIDATE", held.reason)
        }
        val thirdMiss = stabilizer.update(scan(null))
        assertNull(thirdMiss.detection)
        val restarted = stabilizer.update(scan(candidate()))
        assertNull(restarted.detection)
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
