package com.example.fangkemeng.app

import com.example.fangkemeng.battle.SpatialVoxelArt
import com.example.fangkemeng.model.CreatureId
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.*
import kotlin.random.Random

/** 每个伙伴拥有一段独立道路和随机停留时钟；同一伙伴的实体在切页时复用。 */
internal class CampWanderer(private val id: CreatureId, slot: Int, private val roads: List<CampRoad>) : AutoCloseable {
    private val creature = SpatialVoxelArt.creature(id)
    val root = creature.root
    private val transform = requireNotNull(root.components.get(TransformComponent::class.java))
    private var slot = -1
    private var position = Vector3.ZERO
    private var distance = 0f
    private var target = 0f
    private var start = 0f
    private var duration = 0f
    private var elapsed = 0f
    private var wait = Random.nextFloat() * 1.7f + .3f
    private var yaw = -48f
    private var turnFrom = yaw
    private var turnBy = 0f
    private var turnDuration = 0f
    private var turnElapsed = 0f
    private var pivotSample = 0
    private var traceBudget = 4
    private var weight = 0f
    private var cycle = Random.nextDouble()
    private val scale = minOf(1.10f / creature.nominalHeightM, 1.40f / creature.nominalMaxDimensionM)
    private val speed = .16f + Random.nextFloat() * .07f
    init {
        root.setName("Camp:${id.name}")
        transform.setScaleVector(Vector3(scale))
        assign(slot)
    }
    fun assign(slot: Int) {
        if (this.slot == slot) return
        this.slot = slot
        distance = roads[slot].anchor
        position = roads[slot].position(distance)
        target = distance
        yaw = -48f
        duration = 0f
        elapsed = 0f
        turnDuration = 0f
        turnElapsed = 0f
        transform.setPosition(position)
        transform.setEulerAngles(EulerAngles(0f, yaw, 0f))
        android.util.Log.i(TAG, "roadSeat id=${id.name} slot=$slot anchor=$position length=${roads[slot].length}")
    }
    fun update(dt: Float) {
        val road = roads[slot]
        if (duration == 0f) wait -= dt
        if (wait <= 0f && duration == 0f) {
            start = distance
            // 从两端的有效区间取样，至少走过本段道路的四成，避免连续短步。
            val minimumLeg = road.length * .4f
            val before = (start - minimumLeg).coerceAtLeast(0f)
            val after = (road.length - start - minimumLeg).coerceAtLeast(0f)
            val sample = Random.nextFloat() * (before + after)
            target = if (sample < before) sample else start + minimumLeg + (sample - before)
            val leg = abs(target - start)
            elapsed = 0f
            duration = leg / speed
            val destination = road.position(target)
            val wanted = Math.toDegrees(atan2(destination.x - position.x, destination.z - position.z).toDouble()).toFloat()
            turnFrom = (yaw + 180f).mod(360f) - 180f
            turnBy = (wanted - turnFrom + 540f).mod(360f) - 180f
            turnDuration = abs(turnBy) / TURN_RATE
            turnElapsed = 0f
            pivotSample = 0
            android.util.Log.i(TAG, "walkPlan id=${id.name} slot=$slot s0=$start s1=$target distance=$leg " +
                "speed=$speed duration=$duration yaw0=$turnFrom yawDelta=$turnBy turnDuration=$turnDuration")
        }
        var step = 0f
        if (duration > 0f) {
            val remaining = (turnDuration - turnElapsed).coerceAtLeast(0f)
            val turnStep = minOf(dt, remaining)
            if (turnStep > 0f) {
                turnElapsed = if (turnStep == remaining) turnDuration else turnElapsed + turnStep
                val t = (turnElapsed / turnDuration).coerceAtMost(1f)
                // 只走最短转角；起止速度为零，同角度的总时长是原来的二分之一。
                yaw = turnFrom + turnBy * (.5f - .5f * cos(PI.toFloat() * t))
                if (traceBudget > 0 && t * 4 >= pivotSample + 1) {
                    pivotSample = (t * 4).toInt()
                    android.util.Log.i(TAG, "roadTurn id=${id.name} slot=$slot t=$t yaw=$yaw")
                    if (pivotSample == 4) traceBudget--
                }
            }
            val walkStep = dt - turnStep
            if (walkStep > 0f) {
                elapsed = minOf(duration, elapsed + walkStep)
                // 起步、停步的道路速度均为零，脚步周期跟随真实路程减速。
                val fraction = .5f - .5f * cos((elapsed / duration) * PI.toFloat())
                val next = start + (target - start) * fraction
                step = abs(next - distance)
                distance = next
                position = road.position(distance)
                cycle += step / (scale * creature.campStrideMeters)
                if (elapsed >= duration) {
                    duration = 0f
                    wait = .8f + Random.nextFloat() * 2.8f
                }
            }
        }
        val desired = if (step > .000001f) 1f else 0f
        weight += (desired - weight) * (dt * 10f).coerceIn(0f, 1f)
        creature.campMotion(dt, cycle, weight)
        transform.setPosition(position)
        transform.setEulerAngles(EulerAngles(0f, yaw, 0f))
    }
    fun evidence() = "${id.name}:slot=$slot,x=${position.x},y=${position.y},z=${position.z}," +
        "s=$distance,yaw=$yaw,travel=$elapsed/$duration,cycle=$cycle,weight=$weight"
    override fun close() { root.destroy(true) }
    private companion object {
        const val TAG = "FangkemengLantern"
        const val TURN_RATE = 200f
    }
}
