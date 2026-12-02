package com.example.fangkemeng.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.pico.spatial.core.math.Color4
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.util.zip.GZIPInputStream

/** 只解析冻结资产；不在后台访问实体、组件或创建原生资源。 */
internal class LanternAssets(
    val meshCount: Int,
    val lights: List<LanternLight>,
    val cameraSlot: Int,
    val slots: Int,
    val poses: FloatArray,
    val decodeMs: Long,
    val roads: List<CampRoad>,
) {
    companion object {
        /** 解析一份、提交一份；回调结束即可回收临时网格，避免整景占满应用堆。 */
        suspend fun read(app: Context, submit: suspend (Int, Int, LanternMesh, Bitmap?) -> Unit): LanternAssets {
            val textures = mutableSetOf<String>()
            val animatedSlots = mutableSetOf<Int>()
            var decodeMs = 0L
                return app.assets.open("title_scene/title-scene.fgz").use { raw ->
                    DataInputStream(BufferedInputStream(GZIPInputStream(raw, 65536), 65536)).use { input ->
                        with(input) {
                            check(readInt() == 0x46545331)
                            val meshCount = readInt().also { check(it in 1..512) }
                            val lightCount = readInt().also { check(it in 0..8) }
                            check(readInt() == 240)
                            val camera = readInt()
                            fun color() = Color4(readFloat(), readFloat(), readFloat(), 1f)
                            repeat(meshCount) { index ->
                                val began = SystemClock.elapsedRealtime()
                                val slot = readInt()
                                val mode = readInt()
                                val twoSided = readInt() != 0
                                val depth = readInt() != 0
                                val vertices = readInt().also { check(it in 3..500_000) }
                                val indices = readInt().also { check(it > 0 && it % 3 == 0) }
                                val hue = color()
                                val rough = readFloat()
                                val metal = readFloat()
                                val alpha = readFloat()
                                val emissive = color()
                                val texture = readUTF()
                                val atmosphere = texture == "sky" || texture == "mist"
                                // 天空与雾保持原 V 向，其余贴图仍按原加载器翻转。
                                val model = PackedMesh.read(input, vertices, indices, hasUv = true,
                                    flipV = !atmosphere, padding = .001f)
                                val mesh = LanternMesh(slot, mode, twoSided, depth, hue, rough, metal, alpha, emissive, texture,
                                    model)
                                if (slot >= 0) animatedSlots.add(slot)
                                val bitmap = if (texture.isNotEmpty() && textures.add(texture)) {
                                    app.assets.open("title_scene/$texture.png").use {
                                        requireNotNull(BitmapFactory.decodeStream(it)) { "贴图不能解码：$texture" }
                                    }
                                } else null
                                decodeMs += SystemClock.elapsedRealtime() - began
                                try { submit(index, meshCount, mesh, bitmap) }
                                finally { bitmap?.recycle() }
                            }
                            val lights = List(lightCount) { LanternLight(readInt(), color(), readFloat()) }
                            val slots = readInt()
                            check(slots == animatedSlots.size + lightCount + 1)
                            val poses = FloatArray(slots * 240 * 13) { readFloat() }
                            check(read() == -1)
                            LanternAssets(meshCount, lights, camera, slots, poses, decodeMs, CampRoad.load(app.assets))
                        }
                    }
                }
        }
    }
}

internal data class LanternMesh(
    val slot: Int, val mode: Int, val twoSided: Boolean, val depth: Boolean,
    val color: Color4, val roughness: Float, val metalness: Float, val alpha: Float,
    val emissive: Color4, val texture: String, val model: PackedMesh,
)
internal data class LanternLight(val slot: Int, val color: Color4, val radius: Float)
