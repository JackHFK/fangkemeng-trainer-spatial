package com.example.fangkemeng.battle

import android.content.Context
import com.example.fangkemeng.model.CreatureId
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.example.fangkemeng.app.PackedMesh
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import android.util.Log
import org.json.JSONObject

internal object SpatialSkillArt {
    private lateinit var data:JSONObject
    fun init(context:Context) {
        data=JSONObject(context.assets.open("voxel/effects.json").bufferedReader().use { it.readText() })
    }
    fun apply(base:SkillRecipe):SkillRecipe {
        if(!::data.isInitialized) return base
        val art=data.optJSONObject(base.key)?:return base
        val layers=art.optJSONObject("layers")?:return base
        return base.copy(layers=base.layers.map { layer ->
            val l=layers.optJSONObject(layer.label)?:return@map layer
            layer.copy(radius=l.optDouble("radius",layer.radius),width=l.optDouble("width",layer.width),
                count=l.optInt("count",layer.count),shape=l.optString("shape",layer.shape),trail=l.optDouble("trail",layer.trail))
        })
    }
    fun palette(key:String):List<Tint>? {
        if(!::data.isInitialized) return null
        val colors=data.optJSONObject(key)?.optJSONArray("palette")?:return null
        return List(colors.length()){tint(colors.getString(it))}
    }
}

/** 冻结的网页姿态以本地刚体层级载入，网格按可动节点和材质组复用。 */
internal object SpatialVoxelArt {
    private const val LEGACY_RIG_MAGIC = 0x46564f31 // FVO1：导出时无条件交换了三角形后两个索引。
    private const val RIG_MAGIC = 0x46564f32 // FVO2：索引已满足原生背面剔除约定。
    private lateinit var app: Context
    private var packaged = emptySet<String>()
    private val definitions = mutableMapOf<String, VoxelDefinition>()
    private val motion = mutableMapOf<String, Map<String, VoxelClip>>()
    private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private class WarmLoad {
        val promoted = CompletableDeferred<Unit>()
        lateinit var job: Deferred<Unit>
    }
    // 调度与缓存发布统一在主线程；前后台请求只加入同一份任务。
    private val loading = mutableMapOf<String, WarmLoad>()
    fun init(context: Context) {
        app = context.applicationContext
        packaged = app.assets.list("voxel").orEmpty().toSet()
        if ("effects.json" in packaged) SpatialSkillArt.init(app)
    }

    private fun <T> read(key: String, body: DataInputStream.() -> T): T =
        DataInputStream(BufferedInputStream(GZIPInputStream(app.assets.open(
            "voxel/$key.fgz"), 65536), 65536)).use(body)

    @Synchronized
    fun instantiate(key: String): VoxelInstance? {
        if ("$key.fgz" !in packaged) return null
        val def = definitions.getOrPut(key) { prepare(key).let { source ->
            VoxelDefinition(source.nodes.map { node ->
                VoxelNode(node.name,node.parent,node.rest,node.meshes.map { it.create() })
            },source.aliases,source.height,source.maximum)
        } }
        return VoxelInstance(def)
    }

    /** 所有入口共用一份定义和动作缓存；解压解析在后台，原生资源在主线程逐批提交。 */
    suspend fun warm(id: CreatureId) = warmAsset(id.name)

    suspend fun warmAsset(key: String) = warmAsset(key, foreground = true)

    internal suspend fun preloadAsset(key: String) = warmAsset(key, foreground = false)

    private suspend fun warmAsset(key: String, foreground: Boolean) = withContext(Dispatchers.Main.immediate) {
        check("$key.fgz" in packaged) { "缺少资产：$key" }
        if (key in definitions) {
            if (foreground) Log.println(Log.INFO, "FangkemengPreload", "hit asset=$key")
            return@withContext
        }
        val task = loading[key] ?: WarmLoad().also { load ->
            load.job = loadScope.async(start = CoroutineStart.LAZY) {
                try { loadAsset(key, load) }
                finally { if (loading[key] === load) loading.remove(key) }
            }
            loading[key] = load
        }
        if (foreground && task.promoted.complete(Unit)) {
            Log.println(Log.INFO, "FangkemengPreload", "foreground asset=$key joined=${task.job.isActive}")
        }
        task.job.await()
    }

    internal fun cancelBackgroundLoads() {
        val cancelled = loading.filterValues { !it.promoted.isCompleted }
        cancelled.forEach { (key, task) ->
            loading.remove(key)
            task.job.cancel()
        }
    }

    private suspend fun loadAsset(key: String, task: WarmLoad) {
        val timing = com.example.fangkemeng.app.StartupTiming("asset/$key")
        val source=withContext(Dispatchers.IO) { timing.measure("decode") { prepare(key) } }
        val motionKey = if (key.startsWith("trainer-")) "trainer" else key
        val clips=withContext(Dispatchers.IO) {
            timing.measure("motion") {
                if ("$motionKey-motion.fgz" in packaged) readClips(motionKey,source.nodes.size) else emptyMap()
            }
        }
        if(key in definitions) return
        val allocated=mutableListOf<VoxelComponent>()
        try {
            val nodes=mutableListOf<VoxelNode>()
            for(node in source.nodes) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val meshes = node.meshes.map {
                    // 后台每个网格等一个首页帧；前台提升后沿用原有批次节奏。
                    BattleAssetPreloader.awaitSubmission(task.promoted)
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    timing.measure("create") {
                        it.create().also { component -> allocated.add(component) }
                    }
                }
                nodes.add(VoxelNode(node.name,node.parent,node.rest,meshes))
                delay(1)
            }
            if(key !in definitions) {
                definitions[key]=VoxelDefinition(nodes,source.aliases,source.height,source.maximum)
                if (clips.isNotEmpty()) motion[motionKey]=clips
                allocated.clear()
                timing.report()
            }
        } finally {
            allocated.forEach { it.mesh.close();it.material.close() }
        }
    }

    private fun prepare(key:String): PreparedVoxel = read(key) {
            val magic = readInt()
            check(magic == LEGACY_RIG_MAGIC || magic == RIG_MAGIC) { "无效的体素网格格式：$key" }
            val height = readFloat()
            val maximum = readFloat()
            val nodes = List(readInt().also { require(it in 1..512) }) { index ->
                val name = readUTF()
                val parent = readInt().also { require(if (index == 0) it == -1 else it in 0 until index) }
                val rest = FloatArray(11) { readFloat() }
                val meshes = List(readInt().also { require(it in 0..32) }) { meshIndex ->
                    // 伙伴、训练师、场地与球统一保留导出材质的物理受光参数。
                    val roughness = readFloat()
                    val metallic = readFloat()
                    val count = readInt().also { require(it in 1..650_000) }
                    val countIndex = readInt().also { require(it in 3..3_000_000 && it % 3 == 0) }
                    val model = PackedMesh.read(this, count, countIndex,
                        reverseWinding = magic == LEGACY_RIG_MAGIC, padding = .0001f)
                    PreparedVoxelMesh(model,"fang-voxel-$key-$index-$meshIndex",
                        roughness, metallic)
                }
                PreparedVoxelNode(name,parent,rest,meshes)
            }
            val aliases = buildMap { repeat(readInt()) { put(readUTF(), readInt()) } }
            check(read() == -1)
            PreparedVoxel(nodes,aliases,height,maximum)
        }

    @Synchronized
    fun creature(id: CreatureId): SpatialVoxelCreature {
        val instance=requireNotNull(instantiate(id.name)) { "缺少伙伴资产：$id" }
        return SpatialVoxelCreature(instance, clips(id.name,instance.size))
    }

    @Synchronized
    fun clips(id:String,nodeCount:Int): Map<String,VoxelClip> {
        // 七套训练师只有外观不同，动作与节点顺序相同，共用一份冻结数据。
        val key = if (id.startsWith("trainer-")) "trainer" else id
        return motion.getOrPut(key) { readClips(key,nodeCount) }
    }

    private fun readClips(id:String,nodeCount:Int):Map<String,VoxelClip> =
            read("$id-motion") {
                check(readInt()==0x46564d31 && readInt()==nodeCount)
                buildMap {
                    repeat(readInt()) {
                        val name=readUTF()
                        val end=readFloat()
                        val frames=readInt().also { require(it in 2..400) }
                        val stride=7+11*nodeCount
                        put(name,VoxelClip(end,frames,stride,FloatArray(frames*stride){readFloat()}))
                    }
                    check(read()==-1)
                }
            }
}

private data class PreparedVoxel(val nodes:List<PreparedVoxelNode>,val aliases:Map<String,Int>,val height:Float,val maximum:Float)
private data class PreparedVoxelNode(val name:String,val parent:Int,val rest:FloatArray,val meshes:List<PreparedVoxelMesh>)
private data class PreparedVoxelMesh(val model:PackedMesh,val name:String,
    val roughness: Float, val metallic: Float) {
    fun create():VoxelComponent {
        val mesh=model.create(name).apply { toGlobal() }
        var material: Material? = null
        try {
            val pbr = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE)
            material = pbr
            pbr.apply {
                setBaseColor(Color4.WHITE); setRoughness(roughness); setMetallic(metallic); toGlobal()
            }
            return VoxelComponent(mesh,pbr)
        } catch (error: Exception) {
            material?.close()
            mesh.close()
            throw error
        }
    }
}

internal data class VoxelComponent(val mesh: MeshResource,val material:Material)
internal data class VoxelNode(val name:String,val parent:Int,val rest:FloatArray,val meshes:List<VoxelComponent>)
internal class VoxelDefinition(
    private val parts: List<VoxelNode>, private val aliases: Map<String,Int>,
    val height:Float,val maximum:Float,
) {
    val size = parts.size
    fun make(parentOverride: Map<Int, Int>): Array<Entity> = Array(parts.size) { Entity() }.also { nodes ->
        for(i in nodes.indices) {
            val n=parts[i]
            val e=nodes[i]
            e.setName(n.name)
            val parent = parentOverride[i] ?: n.parent
            if(parent>=0) nodes[parent].addChild(e)
            for (m in n.meshes) Entity().apply {
                components.set(ModelComponent(m.mesh,m.material)); e.addChild(this)
            }
        }
    }
    fun index(name:String)=aliases[name]
    fun rest(i:Int)=parts[i].rest
    fun names()=aliases.keys
    fun parent(i:Int)=parts[i].parent
    fun name(i:Int)=parts[i].name
    fun hasMesh(i: Int) = parts[i].meshes.isNotEmpty()

}

internal class VoxelInstance(private val definition:VoxelDefinition) {
    // 导出脚踝含逐帧缩放补偿，必须保留动画父层级和每帧 TRS。
    private val nodes=definition.make(emptyMap())
    private val transforms=nodes.map { requireNotNull(it.components.get(TransformComponent::class.java)) }
    val root=nodes.first()
    val height=definition.height
    val maximum=definition.maximum
    val size=nodes.size
    private val values=Array(size){definition.rest(it).copyOf()}
    private val next=FloatArray(11)
    init { reset() }
    fun node(name:String)=definition.index(name)?.let { nodes[it] }
    internal fun poseEvidence() = (1 until size).joinToString("\n") { i ->
        // 当前提交姿态与层级共用一份数据，调试回放用于核对真实脚踝而非战斗替身。
        "${definition.name(i)}:${definition.parent(i)}:${values[i].joinToString(",")}"
    }
    fun legacyJoints():Map<String,SkillJoint> = definition.names().associateWith { name ->
        val i=requireNotNull(definition.index(name))
        val t=definition.rest(i)
        SkillJoint(nodes[i],v(t[0],t[1],t[2]),v(),v(t[7],t[8],t[9]),null)
    }

    fun reset() = (1 until size).forEach { i ->
        definition.rest(i).copyInto(values[i])
        update(i)
    }
    private fun update(i:Int) {
        val t=values[i]
        transforms[i].apply {
            setPosition(Vector3(t[0],t[1],t[2]))
            setQuaternion(Quat(t[3],t[4],t[5],t[6]))
            setScaleVector(Vector3(t[7],t[8],t[9]))
        }
        val visible=t[10]>.5f
        if(nodes[i].enabled!=visible) nodes[i].enabled=visible
    }
    fun frame(clip:VoxelClip,time:Double,overlay:VoxelClip?=null,alternate:Double=0.0,weight:Float=0f) {
        val u=(time/clip.end).coerceIn(0.0,1.0)*(clip.frames-1)
        val a=floor(u).toInt(); val b=(a+1).coerceAtMost(clip.frames-1);val f=(u-a).toFloat()
        val over=if(overlay!=null) (alternate/overlay.end).coerceIn(0.0,1.0)*(overlay.frames-1) else 0.0
        val oa=floor(over).toInt()
        val ob=if(overlay!=null) (oa+1).coerceAtMost(overlay.frames-1) else oa
        for(i in 1 until size){
            val p=a*clip.stride+7+i*11; val q=b*clip.stride+7+i*11
            val row=values[i]
            blendTransform(clip.data,p,q,f,row)
            if(overlay!=null && weight>.001f) {
                blendTransform(overlay.data,oa*overlay.stride+7+i*11,ob*overlay.stride+7+i*11,(over-oa).toFloat(),next)
                blendRows(row,next,weight)
            }
            update(i)
        }
    }
    fun localPoint(name:String):P? {
        var i=definition.index(name)?:return null
        var point=v()
        // 与可见网格共用同一帧 TRS；不从异步呈现线程读取变换。
        while(i>0) {
            val t=values[i]
            val q=Quat(t[3],t[4],t[5],t[6])
            val p=Vector3((point.x*t[7]).toFloat(),(point.y*t[8]).toFloat(),(point.z*t[9]).toFloat())
            point=q.rotate(p).point()+v(t[0],t[1],t[2])
            i=definition.parent(i)
        }
        return point
    }
    fun look(yaw:Float?,pitch:Float?) {
        val i=definition.index("lookHead")?:definition.index("head")?:return
        val t=values[i]
        val a=Quat(t[3],t[4],t[5],t[6])
        val b=quatXYZ(Math.toRadians((pitch?:0f).toDouble()),Math.toRadians((yaw?:0f).toDouble()),0.0)
        val q=multiply(a,b)
        t[3]=q.x;t[4]=q.y;t[5]=q.z;t[6]=q.w
        update(i)
    }

}

private fun blendRows(a:FloatArray,b:FloatArray,f:Float) {
    val sign=if((3..6).sumOf { (a[it]*b[it]).toDouble() }<0) -1 else 1
    for(k in 0..9) a[k]=a[k]*(1-f)+b[k]*f*(if(k in 3..6)sign else 1)
    val norm=kotlin.math.sqrt((3..6).sumOf { (a[it]*a[it]).toDouble() }).toFloat().coerceAtLeast(.001f)
    for(k in 3..6) a[k]/=norm
    if(f>=.5f) a[10]=b[10]
}

internal data class VoxelClip(val end:Float,val frames:Int,val stride:Int,val data:FloatArray) {
    fun rootAt(time:Double,out:FloatArray) {
        val u=(time/end).coerceIn(0.0,1.0)*(frames-1)
        val a=floor(u).toInt();val b=(a+1).coerceAtMost(frames-1)
        blendTransform(data,a*stride,b*stride,(u-a).toFloat(),out)
    }
}

private fun blendTransform(source:FloatArray,a:Int,b:Int,f:Float,out:FloatArray) {
    val sign=if((3..6).sumOf { (source[a+it]*source[b+it]).toDouble() }<0) -1 else 1
    for(k in 0..6) out[k]=source[a+k]*(1-f)+source[b+k]*f*(if(k>=3) sign else 1)
    val norm=kotlin.math.sqrt((3..6).sumOf { (out[it]*out[it]).toDouble() }).toFloat().coerceAtLeast(.001f)
    for(k in 3..6) out[k]/=norm
    if(out.size>7) {
        for(k in 7..9) out[k]=source[a+k]*(1-f)+source[b+k]*f
        out[10]=source[(if(f<.5f)a else b)+10]
    }
}

internal fun multiply(a: Quat,b:Quat) = Quat(
    a.w*b.x+a.x*b.w+a.y*b.z-a.z*b.y,a.w*b.y-a.x*b.z+a.y*b.w+a.z*b.x,
    a.w*b.z+a.x*b.y-a.y*b.x+a.z*b.w,a.w*b.w-a.x*b.x-a.y*b.y-a.z*b.z)

internal class SpatialVoxelCreature(
    private val instance:VoxelInstance, private val clips:Map<String,VoxelClip>,
): BattleCreature {
    override val root=instance.root
    override var skillPlacement=SkillPlacement()
    override val nominalHeightM=instance.height
    override val nominalMaxDimensionM=instance.maximum
    override val maxAllowedDimensionM=1.85f
    override val joints=instance.legacyJoints()
    private val transform=requireNotNull(root.components.get(TransformComponent::class.java))
    private val keyFrame=FloatArray(7)
    private var time=0.0
    private var strideTime=0.0
    private var sitTime=0f
    private var move=0f
    private var sit=0f
    private var lookYaw:Float?=null
    private var lookPitch:Float?=null
    private var fallTime:Double?=null
    private var delta=v()
    private var facing=Quat(0f,0f,0f,1f)

    override fun tick(dtSec: Float) {
        time+=dtSec
        val f=fallTime
        if(f!=null) {
            if(f<1.16) playDown(f+dtSec)
            fallTime=f+dtSec
            return
        }
        val idle=clips.getValue("idle")
        val walk=clips["follow"]; val settle=clips["sit"]
        sitTime+=(sit-sitTime)*(dtSec*10f).coerceIn(0f,1f)
        if(walk!=null && move>.02f) {
            strideTime+=dtSec*(.5f+move)
            instance.frame(idle,time%idle.end,walk,strideTime%walk.end,move.coerceIn(0f,1f))
        } else instance.frame(idle,time%idle.end,settle,1.0,sitTime)
        if(lookYaw!=null||lookPitch!=null) instance.look(lookYaw,lookPitch)
    }
    override fun attack()=0f
    override fun setCompanionState(headYawDeg: Float?,headPitchDeg: Float?,moveWeight: Float,sitWeight: Float) {
        lookYaw=headYawDeg;lookPitch=headPitchDeg;move=moveWeight;sit=sitWeight
    }
    /** 一整步的模型本地米数；道路米数需先除以实例缩放，再推进周期。 */
    internal val campStrideMeters: Float
        get() = clips.getValue("walk").let { it.data[(it.frames - 1) * it.stride + 2] }

    internal fun campMotion(dtSec: Float, cycle: Double, weight: Float) {
        time += dtSec
        val idle = clips.getValue("idle")
        val walk = clips.getValue("walk")
        instance.frame(idle, time % idle.end, walk, (cycle % 1.0) * walk.end, weight)
    }
    internal fun campPoseEvidence() = instance.poseEvidence()
    fun faint() { fallTime=0.0;playDown(.14) }
    internal fun seekRecovery(seconds:Double) = playDown(seconds)
    private fun baseQuat()=quatXYZ(0.0,Math.toRadians(skillPlacement.yawDeg.toDouble()),0.0)
    private fun playDown(t:Double) {
        val c=clips.getValue("recover")
        instance.frame(c,t)
        c.rootAt(t,keyFrame)
        transform.setPosition((skillPlacement.position+v(0,keyFrame[1]*skillPlacement.scale.y,0)).native())
        transform.setQuaternion(multiply(baseQuat(),Quat(keyFrame[3],keyFrame[4],keyFrame[5],keyFrame[6])))
    }
    fun restore() {
        if(fallTime!=null) return
        instance.reset()
        delta=v();facing=baseQuat()
        transform.setPosition(skillPlacement.position.native())
        transform.setQuaternion(facing)
        transform.setScaleVector(skillPlacement.scale.native())
    }
    fun cast(recipe:SkillRecipe,t:Double,hit:Boolean,frame:SkillCastFrame):Boolean {
        val branch=if(t<recipe.hit||hit) "hit" else "miss"
        val c=clips["${recipe.key}/$branch"]?:return false
        if(t<=0.0||t>=recipe.end) { restore();return true }
        // 游戏到命中时才揭示判定；在一个短运动段内从公共起势过渡到落空轨迹。
        val switch=if(branch=="miss") ((t-recipe.hit)/.105).coerceIn(0.0,1.0).toFloat() else 1f
        val hitClip=if(switch<1f) clips["${recipe.key}/hit"] else null
        if(hitClip!=null) instance.frame(hitClip,t,c,t,switch) else instance.frame(c,t)
        c.rootAt(t,keyFrame)
        if(hitClip!=null) {
            hitClip.rootAt(t,baseFrame)
            for(i in keyFrame.indices) keyFrame[i]=baseFrame[i]*(1-switch)+keyFrame[i]*switch
        }
        val norm=kotlin.math.sqrt((3..6).sumOf { (keyFrame[it]*keyFrame[it]).toDouble() }).toFloat().coerceAtLeast(.001f)
        val rot=Quat(keyFrame[3]/norm,keyFrame[4]/norm,keyFrame[5]/norm,keyFrame[6]/norm)
        val factor=skillPlacement.scale.x
        delta=frame.along*((frame.targetX-SOURCE_X)*keyFrame[0])+v(0,keyFrame[1]*factor,0)+frame.side*(keyFrame[2]*factor)
        facing=multiply(baseQuat(),rot)
        transform.setPosition((skillPlacement.position+delta).native())
        transform.setQuaternion(facing)
        return true
    }
    private val baseFrame=FloatArray(7)
    fun receive(recipe:SkillRecipe,t:Double,hit:Boolean,frame:SkillCastFrame) {
        val idle=clips.getValue("idle")
        val q=if(hit && t>=recipe.hit) (t-recipe.hit).coerceAtLeast(0.0) else 0.0
        val force=if(q>0.0) kotlin.math.exp(-q*5.5)*kotlin.math.sin((q*5.0).coerceAtMost(1.0)*Math.PI) else 0.0
        val react=if(q>0.0 && q<.72) clips["stagger"] else null
        instance.frame(idle,t%idle.end,react,q+.43,.83f)
        facing=multiply(baseQuat(),quatXYZ(-force*.26,0.0,force*.065))
        delta=frame.along*(force*.085)
        transform.setPosition((skillPlacement.position+delta).native())
        transform.setQuaternion(facing)
    }
    fun socket(name:String,frame:SkillCastFrame):P? {
        val part=instance.localPoint(name)?:return null
        val s=skillPlacement.scale
        val world=skillPlacement.position+delta+facing.rotate(v(part.x*s.x,part.y*s.y,part.z*s.z).native()).point()
        return frame.fromWorld(world)
    }
}
