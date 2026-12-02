package com.example.fangkemeng.battle

import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3

/** 七套训练师保留各关卡外观，共用高质量网格链路和同一份指挥动作。 */
internal class VoxelTrainer(level: Int = 1) {
    private val artist = requireNotNull(SpatialVoxelArt.instantiate("trainer-$level")) { "缺少训练师资产：$level" }
    private val animation = SpatialVoxelArt.clips("trainer-$level", artist.size)
    private val ball = requireNotNull(artist.node("ball"))
    val root = artist.root
    val nominalHeightM = 1.6f
    private var commandUntilMs = 0L
    /** 0 = 垂放，1 = 抬到胸前预备投球。 */
    var armRaise = 0f

    /** 敌方伙伴出招前抬手指向擂台；墙钟保证演出时长不随刷新率变化。 */
    fun command() { commandUntilMs = System.currentTimeMillis() + (COMMAND_DURATION_SEC * 1000f).toLong() }
    fun place(pos: Vector3, yawDeg: Float, scale: Float = 1f) {
        root.components.get(TransformComponent::class.java)?.apply {
            setPosition(pos)
            setScaleVector(Vector3(scale))
            setEulerAngles(EulerAngles(0f, yawDeg, 0f))
        }
    }
    fun tick(dtSec: Float) {
        val remaining = (commandUntilMs - System.currentTimeMillis()) / 1000f
        val clip = animation.getValue(if (remaining > 0f) "command" else "arm")
        val time = if (remaining > 0f) ((1 - remaining / COMMAND_DURATION_SEC) * clip.end).toDouble()
            else armRaise.coerceIn(0f, 1f).toDouble()
        artist.frame(clip, time)
        ball.enabled = armRaise > .35f && remaining <= 0f
    }
    fun dispose() { root.destroy(true) }
    private companion object { const val COMMAND_DURATION_SEC = 1.6f }
}
