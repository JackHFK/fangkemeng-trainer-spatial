package com.example.fangkemeng.battle

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3

/** 首页、营地、手册与战斗共用的伙伴实例契约。 */
internal interface BattleCreature {
    val root: Entity
    var skillPlacement: SkillPlacement
    val nominalHeightM: Float
    val nominalMaxDimensionM: Float
    val maxAllowedDimensionM: Float
    val joints: Map<String, SkillJoint>
    fun tick(dtSec: Float)
    /** 触发一次攻击演出，返回推荐演出时长（秒）。 */
    fun attack(): Float
    /** 伴随伙伴的视线和移动/坐下权重；普通战斗伙伴忽略。 */
    fun setCompanionState(headYawDeg: Float?, headPitchDeg: Float?, moveWeight: Float, sitWeight: Float) = Unit
}

internal data class SkillPlacement(val position: P=v(),val scale: P=v(1,1,1),val yawDeg: Float=0f)
internal fun BattleCreature.placeForSkill(position: Vector3,scale: Float,yawDeg: Float) {
    skillPlacement=SkillPlacement(position.point(),v(scale,scale,scale),yawDeg)
    root.components.get(TransformComponent::class.java)?.apply {
        setPosition(position)
        setScaleVector(Vector3(scale,scale,scale))
        setEulerAngles(EulerAngles(0f,yawDeg,0f))
    }
}
