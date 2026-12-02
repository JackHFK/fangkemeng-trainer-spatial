package com.example.fangkemeng.battle

import com.example.fangkemeng.model.StageSceneOption
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

/** 场地沿用冻结布局，共用伙伴资产的倒角和物理材质导出链路。 */
internal class VoxelStageRuntime(val root: Entity) {
    fun tick(dtSec: Float) = Unit
}

internal object VoxelStages {
    fun build(stage: StageSceneOption): VoxelStageRuntime {
        val built = requireNotNull(SpatialVoxelArt.instantiate(stage.id)) { "缺少场地资产：${stage.id}" }
        built.root.components.get(TransformComponent::class.java)
            ?.setPosition(Vector3(0f,0f,BattleScene.ARENA_CENTER_Z))
        return VoxelStageRuntime(built.root)
    }
}
