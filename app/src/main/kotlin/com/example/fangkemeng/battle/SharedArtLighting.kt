package com.example.fangkemeng.battle

import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles

/** 首页已验收的主光、补光和轮廓光；各场景拥有灯光实体并随场景销毁。 */
internal object SharedArtLighting {
    fun create(): Entity = Entity().apply {
        fun light(hue: String, strength: Float, angles: EulerAngles, shadows: Boolean) {
            addChild(Entity().apply {
                components.get(TransformComponent::class.java)?.setEulerAngles(angles)
                components.set(DirectionalLightComponent(Color4.fromSRGBHex(hue), strength, shadows))
            })
        }
        light("0xffefd2ff", 2500f, EulerAngles(-48f, -21f, 0f), true)
        light("0xd6f6faff", 870f, EulerAngles(-34f, 151f, 0f), false)
        light("0xe1f7e8ff", 440f, EulerAngles(-16f, 0f, 0f), false)
    }
}
