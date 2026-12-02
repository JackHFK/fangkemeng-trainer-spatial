package com.example.fangkemeng.debug

import android.util.Log
import android.content.Context
import android.util.AtomicFile
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.fangkemeng.app.GameFrameSystem
import com.example.fangkemeng.app.HOME_WINDOW_CONTAINER_ID
import com.example.fangkemeng.app.MinimizeHomeOnStageResume
import com.example.fangkemeng.app.SpatialFrameLoop
import com.example.fangkemeng.battle.*
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.art.GameAction
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import java.util.concurrent.atomic.AtomicReference
import java.io.File
import kotlinx.coroutines.launch
import kotlin.math.abs

internal const val VOXEL_AUDIT_STAGE="voxel-art-audit"
internal object VoxelAudit {
    val pending=AtomicReference<String?>(null)
    private lateinit var dir:File
    fun init(context:Context) {dir=File(context.filesDir,"voxel-audit").apply { mkdirs() }}
    fun record(name:String,content:String) {
        val write=AtomicFile(File(dir,name))
        val out=write.startWrite()
        try {out.write(content.toByteArray());write.finishWrite(out)}
        catch(t:Throwable){write.failWrite(out);throw t}
    }
}

@Composable
internal fun VoxelAuditDoor() {
    val nav=LocalSpatialNavigator.current
    val scope=rememberCoroutineScope()
    PicoTheme {
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            GameAction(onClick={scope.launch {
                nav.openStage(id=VOXEL_AUDIT_STAGE,style=StageStyle.Mixed)
                nav.minimizeWindowContainer(HOME_WINDOW_CONTAINER_ID)
            }},modifier=Modifier.size(280.dp,66.dp)) { Text("原生美术回放",color=com.example.fangkemeng.ui.PokeColors.Ink) }
        }
    }
}

@Composable
internal fun VoxelAuditStage() {
    MinimizeHomeOnStageResume()
    val nav=LocalSpatialNavigator.current
    val scope=rememberCoroutineScope()
    val loop=remember { SpatialFrameLoop() }
    val ready=remember { arrayOfNulls<AuditScene>(1) }
    DisposableEffect(loop) {
        GameFrameSystem.add(loop)
        onDispose { GameFrameSystem.remove(loop);ready[0]?.dispose() }
    }
    PicoTheme {
        SpatialView(Modifier.fillMaxSize(),attachments={}) { content,_ ->
            val owner=Entity().also { content.addEntity(it) }
            val audit=AuditScene(content).also { ready[0]=it }
            loop.attach(owner) {
                val next=VoxelAudit.pending.getAndSet(null)
                if(next=="exit") scope.launch {
                    nav.restoreWindowContainer(HOME_WINDOW_CONTAINER_ID)
                    nav.closeStage()
                } else audit.tick(it,next)
            }
            VoxelAudit.record("ready","READY")
            Log.i("VoxelAudit","READY")
        }
    }
}

/** 与游戏共用资源工厂、原生 SkillEffectEngine、同一 ECS 更新入口；仅调试包注册。 */
private class AuditScene(private val content:SpatialViewContent) {
    private val effects=SkillEffectEngine(content)
    private val hearts=CompanionHearts(content)
    private val performers=mutableMapOf<CreatureId,BattleCreature>()
    private val campPerformers=mutableMapOf<CreatureId,SpatialVoxelCreature>()
    private var campActor: SpatialVoxelCreature? = null
    private var campSample = 0.0
    private val backdrop=mutableMapOf<String,VoxelStageRuntime>()
    private val trainers=mutableMapOf<Int,VoxelTrainer>()
    private var target:BattleCreature?=null
    private var actor:BattleCreature?=null
    private var trainer:VoxelTrainer?=null
    private var caseId=""
    private var runName=""
    private var requestId=""
    private val results=ArrayList<String>(120)
    private var checkpoints=ArrayDeque<Double>()
    private var playing=false
    private var runAll=false
    private var count=0
    private var failureCount=0
    private var age=0.0
    private var waited=0f
    private var neutralPosition=Vector3.ZERO
    private var isTargetHit=false
    private var petMode=""
    private var restoreOcclusion: (() -> Unit)? = null
    private val a=Vector3(-.83f,.21f,-3.25f)
    private val b=Vector3(.83f,.21f,-3.48f)
    private val allCases=DemoData.availableSpecies().flatMap { sp ->
        DemoData.movesFor(sp.creatureId).flatMap { m ->
            val k=SkillVfx.recipe(m).key
            listOf("${sp.creatureId.name}/$k/hit","${sp.creatureId.name}/$k/miss")
        }
    }
    private val matrix=ArrayDeque<String>()
    private fun reset() {
        restoreOcclusion?.invoke()
        restoreOcclusion = null
        effects.clear()
        target?.root?.enabled=false
        actor?.root?.enabled=false
        trainer?.root?.enabled=false
        target=null;actor=null;trainer=null
        backdrop.values.forEach { it.root.enabled=false }
        checkpoints.clear()
        playing=false;petMode="";age=0.0
        campActor=null
    }
    private fun stage(stage: StageSceneOption) {
        val room=backdrop.getOrPut(stage.id) { VoxelStages.build(stage).also{content.addEntity(it.root)} }
        room.root.enabled=true
        room.root.components.get(TransformComponent::class.java)?.setPosition(Vector3(0f,.21f,-3.47f))
    }
    private fun create(id: CreatureId):BattleCreature = performers.getOrPut(id) {
        requireNotNull(SpatialVoxelArt.creature(id)).also { content.addEntity(it.root) }
    }
    private fun nextCase(key:String,all:Boolean) {
        reset()
        caseId=key
        val moveCase=key.split('/')
        val sample=moveCase[0]
        val s=SceneCatalog.stages.find{it.id==sample}
        when {
            s!=null -> { stage(s);report("scene=${s.id}");return }
            sample.startsWith("trainer-")-> {
                val n=sample.substringAfter('-').toInt().coerceIn(1,7)
                trainer=trainers.getOrPut(n){VoxelTrainer(n).also{content.addEntity(it.root)}}
                requireNotNull(trainer).apply {
                    root.enabled=true;place(Vector3(0f,.20f,-2.8f),-12f);armRaise=.72f;tick(.01f)
                    if(moveCase.getOrNull(1)=="command") command()
                }
                report("trainer=$n");return
            }
        }
        val id=CreatureId.valueOf(sample)
        if (moveCase.getOrNull(1)?.startsWith("camp") == true) {
            val partner = campPerformers.getOrPut(id) {
                SpatialVoxelArt.creature(id).also { content.addEntity(it.root) }
            }
            actor=partner;campActor=partner;partner.root.enabled=true
            partner.placeForSkill(Vector3(0f,.23f,-2.8f),1.20f,-28f)
            petMode=moveCase[1]
            campSample=moveCase.getOrNull(2)?.toDoubleOrNull() ?: 0.0
            partner.campMotion(0f,campSample,if(petMode=="camp-idle")0f else 1f)
            VoxelAudit.record("camp-pose","$requestId $runName\n${partner.campPoseEvidence()}")
            report("camp=${id.name} cycle=$campSample stride=${partner.campStrideMeters}")
            return
        }
        val caster=create(id)
        caster.root.enabled=true;actor=caster
        if(moveCase.getOrNull(1)=="down") {
            stage(SceneCatalog.stages[0])
            caster.placeForSkill(Vector3(0f,.21f,-2.88f),1f,-32f)
            (caster as SpatialVoxelCreature).seekRecovery(moveCase[2].toDouble())
            report("recovery=${moveCase[2]}")
            return
        } else if(moveCase.getOrNull(2)?.startsWith("occlusion-") == true) {
            caster.placeForSkill(Vector3(0f,.23f,-2.65f), 1.20f, moveCase[1].toFloat())
            caster.tick(.01f)
            val mode = moveCase[2].removePrefix("occlusion-")
            report(occlusionProbe(caster.root, mode))
            return
        } else if(moveCase.size<3) {
            caster.placeForSkill(Vector3(0f,.23f,-2.65f),1.20f,moveCase.getOrNull(1)?.toFloatOrNull()?:-28f)
            caster.tick(.01f)
            petMode=moveCase.getOrNull(1)?.takeIf { it in setOf("follow","sit","look","pet") }.orEmpty()
            if(petMode=="look"||petMode=="pet") caster.setCompanionState(-35f,8f,0f,.85f)
            else if(petMode=="follow") caster.setCompanionState(null,null,1f,0f)
            else if(petMode=="sit") caster.setCompanionState(null,null,0f,1f)
            if(petMode=="pet") hearts.play(Vector3(0f,1.09f,-2.65f))
            report("rig=${id.name}");return
        }
        if(!all) {
            stage(SceneCatalog.stages[0])
        }
        val receiver=create(if(id==CreatureId.WATER_TURTLE) CreatureId.BIRD else CreatureId.WATER_TURTLE)
        receiver.root.enabled=true;target=receiver
        caster.placeForSkill(a,1f,82f)
        receiver.placeForSkill(b,1f,-45f)
        val move=DemoData.movesFor(id).first { SkillVfx.recipe(it).key==moveCase[1] }
        val recipe=SkillVfx.recipe(move)
        neutralPosition=a
        isTargetHit=moveCase[2]=="hit"
        effects.launch(move,a,b,source=caster,target=receiver,externalClock=true)
        checkpoints.addAll(if(all) listOf((recipe.cast+recipe.hit)*.5,recipe.hit+.12)
            else listOf(moveCase.getOrNull(3)?.toDoubleOrNull()?.coerceIn(.07,recipe.end-.05)?:recipe.hit-.12))
        activeMove=move
        advance()
    }
    /** 同姿态的一次只改一个变量；测试材质在切例和退出时恢复。 */
    private fun occlusionProbe(root: Entity, mode: String): String {
        fun descendants(entity: Entity): Sequence<Entity> = sequence {
            yield(entity)
            for (child in entity.getChildren()) yieldAll(descendants(child))
        }
        fun materialOf(entity: Entity) = entity.components.get(ModelComponent::class.java)
            ?.materials?.filterIsInstance<UnlitMaterial>().orEmpty()
        val entities = descendants(root).toList()
        val materials = entities.flatMap(::materialOf).distinct()
        val part = mode.removePrefix("front-").takeIf { mode.startsWith("front-") }
        val partMaterials = entities.filter { part != null && it.getName().substringAfter(':') == part }
            .flatMap { entity -> entity.getChildren().flatMap(::materialOf) }.toSet()
        val original = materials.map { Triple(it.getDepthTest(), it.getDepthWrite(), it.getCullingMode()) }
        val meshCalibration = mutableListOf<Entity>()
        val newMaterials = mutableListOf<UnlitMaterial>()
        val target = mode.removePrefix("hide-").takeIf { mode.startsWith("hide-") }
        val hidden = entities.filter { target != null && it.getName().substringAfter(':') == target }
        hidden.forEach { it.enabled = false }
        fun applyMode(material: UnlitMaterial) {
            when (mode) {
                "depth-on" -> material.setDepthTest(true)
                "depth-off" -> material.setDepthTest(false)
                "write-on" -> material.setDepthWrite(true)
                "write-off" -> material.setDepthWrite(false)
                "cull-front" -> material.setCullingMode(MaterialCullingMode.FRONT)
                "cull-back" -> material.setCullingMode(MaterialCullingMode.BACK)
                "cull-none" -> material.setCullingMode(MaterialCullingMode.NONE)
            }
        }
        materials.forEach(::applyMode)
        partMaterials.forEach { it.setCullingMode(MaterialCullingMode.FRONT) }
        // 后盒更宽、稍偏右；深度有效时近盒覆盖两盒的交叠区域。
        for ((z, x, tint) in listOf(Triple(-2.55f, -.54f, "0xFFDB36FF"), Triple(-2.84f, -.51f, "0x5067E8FF"))) {
            val mat = UnlitMaterial.create(BlendingMode.OPAQUE).also {
                it.setBaseColor(Color4.fromSRGBHex(tint))
                applyMode(it)
                newMaterials += it
            }
            val mesh = MeshResource.createBox(Vector3(.17f, .17f, .025f))
            Entity().apply {
                components.set(ModelComponent(mesh, mat))
                components.get(TransformComponent::class.java)?.setPosition(Vector3(x, .68f, z))
                content.addEntity(this)
            }.let(meshCalibration::add)
        }
        restoreOcclusion = {
            for ((i, m) in materials.withIndex()) {
                val (test, write, cull) = original[i]
                m.setDepthTest(test); m.setDepthWrite(write); m.setCullingMode(cull)
            }
            hidden.forEach { it.enabled = true }
            meshCalibration.forEach { it.destroy(true) }
            newMaterials.forEach { it.close() }
        }
        return "mode=$mode original=${original.toSet()} applied=${materials.map {
            Triple(it.getDepthTest(), it.getDepthWrite(), it.getCullingMode())
        }.toSet()} count=${materials.size} targeted=${partMaterials.size} hidden=${hidden.map { it.getName() }}"
    }
    private var activeMove:Move?=null
    private fun advance() {
        val move=requireNotNull(activeMove);val recipe=SkillVfx.recipe(move)
        age=checkpoints.removeFirst()
        if(age>=recipe.hit) effects.resolveImpact(move,isTargetHit)
        effects.advanceTo(age)
        waited=0f;playing=true
    }
    private fun report(details:String) {
        VoxelAudit.record("frame","$requestId FRAME $runName $details")
        Log.i("VoxelAudit","FRAME $caseId $details")
    }
    fun tick(dt:Float, command:String?) {
        if(command!=null) {
            requestId=command.substringBefore(':')
            runName=command.substringAfter(':')
            if(runName=="matrix") {
                runAll=true;count=0;failureCount=0;results.clear()
                matrix.clear();matrix.addAll(allCases)
                nextCase(matrix.removeFirst(),true)
            }
            else { runAll=false;nextCase(runName,false) }
        }
        trainer?.tick(dt)
        if(petMode.startsWith("camp")) {
            if(petMode=="camp-live") {
                age+=dt
                val moveTime=age.coerceAtMost(3.2)
                val weight=if(age<3.2)(age/.18).coerceAtMost(1.0) else (1-(age-3.2)/.18).coerceIn(0.0,1.0)
                val partner=requireNotNull(campActor)
                partner.campMotion(dt,moveTime/1.3,weight.toFloat())
                val distance=moveTime.toFloat()/1.3f*partner.campStrideMeters*1.20f
                partner.root.components.get(TransformComponent::class.java)?.setPosition(
                    Vector3(-.46947f*distance,.23f,-2.8f+.88295f*distance))
                if(age<3.6) VoxelAudit.record("camp-pose","$requestId $runName age=$age cycle=${moveTime/1.3} weight=$weight\n${partner.campPoseEvidence()}")
            }
        } else if(petMode.isNotEmpty()) actor?.tick(dt)
        if(petMode=="follow") {
            age+=dt
            actor?.root?.components?.get(TransformComponent::class.java)
                ?.setPosition(Vector3(-.48f+age.coerceAtMost(2.0).toFloat()*.44f,.23f,-2.65f))
        }
        hearts.tick(dt,Vector3(0f,1.65f,0f))
        effects.tick(dt)
        if(!playing) return
        waited+=dt
        if(!effects.publishedFrameAt(age) && waited<1.6f) return
        val published=effects.publishedFrameAt(age)
        if(runAll && !published) failureCount++
        if(checkpoints.isNotEmpty()) { advance();return }
        playing=false
        if(!runAll) { report("fx=$published age=$age");return }
        val response=target?.root?.components?.get(TransformComponent::class.java)?.position
        val responseTravel=if(response==null) -1f else abs(response.x-b.x)+abs(response.z-b.z)
        val branchOk=if(isTargetHit) responseTravel>.01f else responseTravel in 0f..002f
        if(!branchOk) failureCount++
        effects.advanceTo(SkillVfx.recipe(requireNotNull(activeMove)).end)
        val char=actor?.root?.components?.get(TransformComponent::class.java)?.position
        val restored=char!=null && abs(char.x-neutralPosition.x)<.002f && abs(char.y-neutralPosition.y)<.002f &&
            abs(char.z-neutralPosition.z)<.002f && !effects.active
        if(!restored) failureCount++
        count++
        val result="MATRIX $caseId published=$published response=$branchOk restored=$restored"
        results+=result
        Log.i("VoxelAudit",result)
        if(matrix.isEmpty()) {
            runAll=false
            VoxelAudit.record("matrix",results.joinToString("\n"))
            report("TOTAL=$count failures=$failureCount")
        } else nextCase(matrix.removeFirst(),true)
    }
    fun dispose() { restoreOcclusion?.invoke(); effects.dispose();hearts.dispose() }
}
