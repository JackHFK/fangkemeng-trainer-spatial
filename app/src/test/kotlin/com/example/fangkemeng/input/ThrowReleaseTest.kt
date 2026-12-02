package com.example.fangkemeng.input

import com.example.fangkemeng.input.ThrowRelease.Action
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Test

class ThrowReleaseTest {
    private val detector = HandGestureDetector()
    private val release = ThrowRelease()

    private fun frame(x: Float, extension: Float): Action {
        val origin = Vector3(x, 0f, 0f)
        return update(mapOf(
            "WRIST" to origin, "PALM" to origin, "INDEX_TIP" to Vector3(x, extension, 0f),
        ))
    }

    private fun update(joints: Map<String, Vector3>?): Action {
        val side = HandSide.RIGHT
        val stable = detector.update(side, joints, 1f / 60f)
        return release.update(stable, detector.rawPose(side), detector.speed(side))
    }

    private fun fist(x: Float = 0f) = frame(x, .05f)
    private fun open(x: Float) = frame(x, .15f)
    private fun grip(x: Float = 0f) {
        repeat(4) { assertEquals(Action.NONE, fist(x)) }
        assertEquals(Action.HOLD, fist(x))
    }

    @Test fun fastClenchedHandDoesNotThrow() {
        grip()
        assertEquals(Action.HOLD, fist(.06f))
        assertEquals(Action.HOLD, fist(.12f))
    }

    @Test fun fastReleaseWaitsForDebounceThenThrowsOnce() {
        grip()
        // 移动发生在开始松掌时，稳定张掌前追踪位置不再移动。
        repeat(4) { assertEquals(Action.HOLD, open(.06f)) }
        assertEquals(Action.THROW, open(.06f))
        assertEquals(Action.NONE, open(.14f))
    }

    @Test fun falseOpenDoesNotLeakSpeedIntoNextSlowRelease() {
        grip()
        assertEquals(Action.HOLD, open(.10f))
        repeat(5) { assertEquals(Action.HOLD, fist(.10f)) }
        repeat(4) { assertEquals(Action.HOLD, open(.10f)) }
        assertEquals(Action.RELEASE, open(.10f))
        assertEquals(Action.NONE, open(.20f))
    }

    @Test fun trackingLossCancelsGripAndOpenHandCannotThrowAfterRecovery() {
        grip()
        fist(.06f)
        assertEquals(Action.RELEASE, update(null))
        repeat(5) { assertEquals(Action.NONE, open(.50f + it * .06f)) }
        grip(.74f)
        repeat(4) { assertEquals(Action.HOLD, open(.81f)) }
        assertEquals(Action.THROW, open(.81f))
    }

    @Test fun incompleteTrackingFrameAlsoReleasesHeldBall() {
        grip()
        assertEquals(Action.RELEASE, update(mapOf("PALM" to Vector3(0f, 0f, 0f))))
        repeat(5) { assertEquals(Action.NONE, open(.06f + it * .06f)) }
    }
}
