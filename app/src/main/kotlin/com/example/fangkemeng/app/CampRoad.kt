package com.example.fangkemeng.app

import android.content.res.AssetManager
import com.pico.spatial.core.math.Vector3
import org.json.JSONArray
import kotlin.math.hypot

/** Camp path measured along the road. / 以道路水平弧长定位伙伴，中央石板为起点。 */
internal class CampRoad(private val stones: List<Vector3>) {
    private val ends = stones.zipWithNext().runningFold(0f) { sum, (a, b) ->
        sum + hypot(b.x - a.x, b.z - a.z)
    }
    val length = ends.last()
    val anchor = ends[1]

    fun position(distance: Float): Vector3 {
        val s = distance.coerceIn(0f, length)
        val next = (1..ends.lastIndex).first { s <= ends[it] }
        val a = stones[next - 1]
        val b = stones[next]
        val t = (s - ends[next - 1]) / (ends[next] - ends[next - 1])
        // 升降在石板中心之间平滑过渡，路线不穿越不同台阶带。
        val h = t * t * (3f - 2f * t)
        return Vector3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * h, a.z + (b.z - a.z) * t)
    }

    companion object {
        fun load(assets: AssetManager): List<CampRoad> {
            val roads = assets.open("title_scene/camp-roads.json").bufferedReader().use { JSONArray(it.readText()) }
            check(roads.length() == 3)
            return List(roads.length()) { slot ->
                val a = roads.getJSONArray(slot)
                check(a.length() == 3)
                CampRoad(List(a.length()) { index ->
                    val p = a.getJSONArray(index)
                    Vector3(p.getDouble(0).toFloat(), p.getDouble(1).toFloat(), p.getDouble(2).toFloat())
                })
            }
        }
    }
}
