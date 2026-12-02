package com.example.fangkemeng.input

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureChargeTrackerTest {
    private val tracker = GestureChargeTracker()
    private val dt = 1f / 60f

    private fun frame(x: Float) = tracker.update(Vector3(x, 0f, 0f), dt)

    @Test fun reacquiringHandDoesNotCountDisplacementDuringTrackingLoss() {
        tracker.begin()
        assertEquals(0f, frame(0f), 0f)
        assertEquals(0f, tracker.update(null, dt), 0f)
        assertEquals("恢复后的第一帧只建立位置", 0f, frame(.50f), 0f)
        assertTrue("连续追踪后仍能蓄力", frame(.65f) > .05f)
    }

    @Test fun trackingLossDecaysExistingChargeAndKeepsWindowRunning() {
        tracker.begin()
        frame(0f)
        val beforeLoss = frame(.20f)
        val duringLoss = tracker.update(null, dt)
        assertTrue(duringLoss in 0f..<beforeLoss && duringLoss > 0f)
        val afterLoss = frame(.70f)
        assertTrue(afterLoss in 0f..duringLoss && afterLoss > 0f)
        assertEquals(4 * dt, tracker.elapsed, 1e-6f)
    }
}
