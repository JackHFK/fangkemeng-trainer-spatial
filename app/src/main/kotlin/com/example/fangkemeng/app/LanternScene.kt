package com.example.fangkemeng.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.fangkemeng.model.CreatureId
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.System as SpatialSystem
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.*
import com.pico.spatial.ui.foundation.content.SpatialView
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import com.pico.spatial.ui.design.Text

internal enum class LanternPage { TITLE, CAMP, ROUTE, BOOK, HIDDEN }
internal data class LanternLoading(val progress: Float = 0f, val ready: Boolean = false, val failed: Boolean = false)

/** 主窗口只创建一次 SpatialView；普通导航只切换场景状态和附件里的页面。 */
@Composable
internal fun LanternSceneView(
    modifier: Modifier,
    playing: Boolean = true,
    party: List<CreatureId>? = null,
    seconds: Float? = null,
    page: LanternPage = if (party == null) LanternPage.TITLE else LanternPage.CAMP,
    overlay: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val scene = remember { LanternScene(context, seconds) }
    val popups = remember { mutableStateListOf<ReviewPopupSlot>() }
    val foreground = popups.isNotEmpty()
    SideEffect { scene.configure(lifecycle.isAtLeast(Lifecycle.State.RESUMED), playing, page, party.orEmpty(), foreground) }
    BoxWithConstraints(modifier) {
        val size = with(LocalDensity.current) { IntSize(maxWidth.roundToPx(), maxHeight.roundToPx()) }
        SpatialView(Modifier.fillMaxSize(), initial = { content, _ -> scene.attach(content, scope) },
            update = { content, attachments ->
                attachments.entity("lantern-controls")?.let { scene.attachPanel(content, it) }
                attachments.entity("lantern-popups")?.let { scene.attachPopupPanel(content, it) }
            },
            attachments = {
                if (overlay != null && size.width > 0 && size.height > 0) {
                    AttachmentPanel("lantern-controls", size) {
                        CompositionLocalProvider(LocalPopupStack provides popups) {
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxSize().then(
                                    if (popups.isEmpty()) Modifier else Modifier.clearAndSetSemantics {}
                                )) {
                                    // 全局门禁：完整首页和三维内容都只在同一次就绪后出现。
                                    if (page == LanternPage.HIDDEN || scene.loading.ready) overlay()
                                    else LanternLoadingOverlay(scene.loading, scene::retry)
                                }
                                if (popups.isNotEmpty()) ReviewInputShield()
                            }
                        }
                    }
                    AttachmentPanel("lantern-popups", size) {
                        Box(Modifier.fillMaxSize()) {
                            popups.forEachIndexed { index, slot ->
                                key(slot) {
                                    CompositionLocalProvider(LocalForegroundInput provides (index == popups.lastIndex)) {
                                        slot.draw()
                                    }
                                }
                            }
                        }
                    }
                }
            })
    }
    DisposableEffect(scene) {
        LanternSceneSystem.add(scene)
        onDispose { LanternSceneSystem.remove(scene); scene.close() }
    }
}

@Composable
private fun LanternLoadingOverlay(state: LanternLoading, onRetry: () -> Unit) {
    if (state.ready) return
    ReviewFrame {
        HomeWordmark(227, 452, 197)
        CenterCaption(if (state.failed) "营地未能载入" else "营地正在醒来…", 424, 32, bold = true)
        if (state.failed) Action("重试", 685, 502, 230, 58, onRetry, ReviewTone.Gold, size = 26)
        else {
            CenterCaption("${(state.progress * 100).toInt()}%", 521, 22, ReviewInk.mint)
            ReviewPlate(ReviewTone.Dark, rect(550, 491, 500, 10))
            if (state.progress > 0f) ReviewPlate(ReviewTone.Gold, rect(550, 491, (500 * state.progress).toInt(), 10))
        }
    }
}

/** 所有网格直接挂到窗口空间；资源和实体的生命周期跟随主窗口。 */
internal class LanternScene(private val app: Context, private val fixedSeconds: Float?) : AutoCloseable {
    var loading by mutableStateOf(LanternLoading())
        private set
    private val placementOwner = Entity()
    private var fittedSceneRoot = Entity()
    private var world = Entity()
    private val owned = mutableListOf<Resource>()
    private val moving = mutableListOf<Node>()
    private var assets: LanternAssets? = null
    private var surface: SpatialViewContent? = null
    private var panel: Entity? = null
    private var popupPanel: Entity? = null
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var elapsed = 0f
    private var frame = -1
    private var page = LanternPage.TITLE
    private var active = true
    private var playing = true
    private var foreground = false
    private var disposed = false
    private var viewport: Vector3? = null
    private var settled = 0f
    private var desiredParty = emptyList<CreatureId>()
    private var displayedParty: List<CreatureId>? = null
    private val partners = mutableMapOf<CreatureId, CampWanderer>()
    private var partyJob: Job? = null
    private var loadStarted = 0L
    private var lastMotionLog = 0f
    private var diagnosticAt = 0L
    private var panelDepth = Float.NaN
    private var plannedMaxZ = 0f
    private var plannedTop = 0f
    private var visibleFrames = 0
    // 先沿竖轴横摆，再向下观察。绕窗口 X 轴俯视，避免随模型横摆产生画面侧滚。
    private val displayRotation = run {
        val pitch = Math.toRadians(9.0).toFloat() * .5f
        val yaw = Math.toRadians(73.0).toFloat() * .5f
        Quat(sin(pitch) * cos(yaw), cos(pitch) * sin(yaw), sin(pitch) * sin(yaw),
            cos(pitch) * cos(yaw))
    }

    private data class Node(
        val slot: Int, val entity: Entity, val hue: Color4? = null,
        val light: PointLightComponent? = null, val pbr: PhysicallyBasedMaterial? = null,
        val unlit: UnlitMaterial? = null,
    )
    private fun Entity.transform() = requireNotNull(components.get(TransformComponent::class.java))
    private fun <T : Resource> own(value: T) = value.also { value.toGlobal(); owned.add(it) }

    fun configure(active: Boolean, playing: Boolean, page: LanternPage, party: List<CreatureId>, foreground: Boolean) {
        this.active = active
        this.playing = playing
        this.foreground = foreground
        if (!active || page == LanternPage.HIDDEN) com.example.fangkemeng.battle.BattleAssetPreloader.pauseHome()
        desiredParty = party.take(3).distinct()
        if (this.page != page) {
            Log.i(TAG, "page=$page scene=${identity()} reuse=${assets != null}")
            this.page = page
            frame = -1
        }
    }
    fun attach(content: SpatialViewContent, scope: CoroutineScope) {
        if (disposed || surface != null) return
        surface = content
        this.scope = scope
        placementOwner.setName("Lantern:placementOwner")
        content.addEntity(placementOwner)
        placementOwner.addChild(fittedSceneRoot)
        fittedSceneRoot.addChild(world)
        world.transform().setQuaternion(displayRotation)
        fittedSceneRoot.enabled = false
        retry()
    }
    fun attachPanel(content: SpatialViewContent, entity: Entity) {
        if (panel === entity) return
        panel = entity
        content.addEntity(entity)
        viewport = null
    }

    fun attachPopupPanel(content: SpatialViewContent, entity: Entity) {
        if (popupPanel === entity) return
        popupPanel = entity
        entity.enabled = false
        content.addEntity(entity)
        panelDepth = Float.NaN
    }

    fun retry() {
        if (disposed || job?.isActive == true) return
        if (assets != null) {
            updateParty()
            return
        }
        job = scope?.launch {
            loading = LanternLoading()
            settled = 0f
            viewport = null
            loadStarted = SystemClock.elapsedRealtime()
            try {
                // 首先让附件有机会显示，解压和贴图解码移到后台。
                yield()
                val textures = mutableMapOf<String, TextureResource>()
                val timing = StartupTiming("environment")
                var submitMs = 0L
                val data = withContext(Dispatchers.IO) { LanternAssets.read(app) { index, count, source, bitmap ->
                  withContext(Dispatchers.Main) {
                    ensureActive()
                    val began = SystemClock.elapsedRealtime()
                    if (bitmap != null) textures[source.texture] = timing.measure("texture") {
                        own(TextureResource.create(bitmap))
                    }
                    val mesh = timing.measure("mesh") {
                        own(source.model.create("lantern-$index"))
                    }
                    val entity = timing.measure("entity") { Entity().also { world.addChild(it) } }
                    if (source.mode == 0) {
                        val material = timing.measure("material") { own(PhysicallyBasedMaterial.create(BlendingMode.OPAQUE)).apply {
                            setBaseColor(source.color)
                            textures[source.texture]?.let(::setBaseColorTexture)
                            setRoughness(source.roughness)
                            setMetallic(source.metalness)
                            if (source.twoSided) setCullingMode(MaterialCullingMode.NONE)
                        } }
                        timing.measure("component") { entity.components.set(ModelComponent(mesh, material)) }
                        if (source.slot >= 0) moving.add(Node(source.slot, entity, source.emissive, pbr = material))
                    } else {
                        val material = timing.measure("material") { own(UnlitMaterial.create(
                            if (source.mode == 2) BlendingMode.TRANSPARENT else BlendingMode.OPAQUE)).apply {
                            setApplyToneMapping(false)
                            setBaseColor(source.color)
                            setDepthWrite(source.depth)
                            textures[source.texture]?.let(::setBaseColorTexture)
                            if (source.twoSided) setCullingMode(MaterialCullingMode.NONE)
                            setOpacity(source.alpha)
                        } }
                        timing.measure("component") { entity.components.set(ModelComponent(mesh, material)) }
                        if (source.slot >= 0) moving.add(Node(source.slot, entity, unlit = material))
                    }
                    loading = LanternLoading(.04f + .86f * (index + 1) / count)
                    submitMs += SystemClock.elapsedRealtime() - began
                    // 按网格提交，每批让出主线程，不阻塞控件和加载提示。
                    delay(1)
                  }
                } }
                timing.report()
                Log.i(TAG, "decode scene=${identity()} ms=${data.decodeMs} submitMs=$submitMs")
                data.lights.forEach { source ->
                    val entity = Entity()
                    world.addChild(entity)
                    val light = PointLightComponent(source.color, 0f, source.radius)
                    entity.components.set(light)
                    moving.add(Node(source.slot, entity, light = light))
                }
                world.addChild(com.example.fangkemeng.battle.SharedArtLighting.create())
                // 网格提交后只保留轻量姿态数据，不把解压后的数百万顶点留在 Kotlin 堆中。
                assets = data
                applyFrame()
                loading = LanternLoading(.94f)
                Log.i(TAG, "submit scene=${identity()} meshes=${data.meshCount} ms=${SystemClock.elapsedRealtime() - loadStarted}")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.e(TAG, "原生场景加载失败", error)
                clearScene()
                loading = LanternLoading(failed = true)
            }
        }
    }

    private fun applyFrame() {
        val data = assets ?: return
        val time = fixedSeconds ?: 5.125f
        val next = (time * 24).toInt().mod(240)
        if (next == frame) return
        moving.forEach { node ->
            val n = (next * data.slots + node.slot) * 13
            fun v(i: Int) = data.poses[n + i]
            node.entity.transform().apply {
                setPosition(Vector3(v(0), v(1), v(2)))
                setQuaternion(Quat(v(3), v(4), v(5), v(6)))
                setScaleVector(Vector3(v(7), v(8), v(9)))
            }
            node.entity.enabled = v(10) > .5f
            node.light?.intensity = v(11) * 28f
            node.pbr?.let { material -> node.hue?.let { hue ->
                material.setEmissiveColor(Color4(hue.red * v(11), hue.green * v(11), hue.blue * v(11), 1f))
            } }
            node.unlit?.setOpacity(v(12))
        }
        frame = next
    }

    private fun fit(content: SpatialViewContent): Boolean {
        if (assets == null) return false
        val corner = content.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, content.localSpatialCoordinateSpace)
        val half = Vector3(abs(corner.x), abs(corner.y), abs(corner.z))
        if (half.x <= .01f || half.y <= .01f) {
            diagnostic("fit waiting half=$half")
            return false
        }
        if (viewport == half) return true
        // 先完成内部支撑关系，再按完整包围盒统一缩放；不依赖原片裁切机位。
        // 内部包围盒相对 fittedSceneRoot，不含上一轮外层 fit。
        // 原生变换异步提交；同一帧 reset 再读 owner 会读到旧 fit，形成放大反馈。
        val bounds = world.getVisualBounds(fittedSceneRoot, recursive = true, enabledOnly = false)
        if (bounds.size.x <= .01f || bounds.size.y <= .01f) return false
        // 控件使用居中的版心，模型使用整个窗口的底部安全区。
        val designHalfY = minOf(half.y, half.x * 9f / 16f)
        val bottom = -half.y * .92f
        val top = -designHalfY * .08f
        val scale = minOf(half.x * 1.96f / bounds.size.x,
            (top - bottom) / bounds.size.y, half.z * 1.96f / bounds.size.z.coerceAtLeast(.001f))
        // 三轴统一放大；底部留半高的 8%，涵盖当前机位的前缘透视，后缘留半深的 1%。
        val z = -half.z + half.z * .01f - bounds.min.z * scale
        plannedMaxZ = bounds.max.z * scale + z
        plannedTop = top
        fittedSceneRoot.transform().apply {
            setScaleVector(Vector3(scale))
            setPosition(Vector3(-bounds.center.x * scale, bottom - bounds.min.y * scale, z))
        }
        // AttachmentPanel 的宽高由 SpatialUI 按声明的窗口像素尺寸布局。
        // 它没有模型包围盒，不能用 getVisualBounds 判定附件是否就绪。
        viewport = half
        val geometry = world.getVisualBounds(world, recursive = true, enabledOnly = false)
        Log.i(TAG, "fit scene=${identity()} half=$half scale=$scale sourceSize=${geometry.size} " +
            "intrinsicMeters=${geometry.size * scale} rawProjected=$bounds top=$top bottom=$bottom")
        return true
    }

    private fun placePanel(half: Vector3) {
        val entity = popupPanel ?: return
        entity.enabled = foreground
        // 仅移动弹窗附件；首页标题和按钮保持在原平面。
        val depth = (maxOf(plannedMaxZ, 0f) + .022f).coerceAtMost(half.z * .98f)
        if (depth != panelDepth) {
            entity.transform().apply {
                // 前景书页随模型前缘前移后，下移半高的 8%，让出主面标题下的状态条。
                setPosition(Vector3(0f, -half.y * .08f, depth))
                setScaleVector(Vector3(.78f))
            }
            panelDepth = depth
            Log.i(TAG, "popupDepth scene=${identity()} z=$depth scale=.78 modelMaxZ=$plannedMaxZ")
        }
    }

    fun update(context: SceneUpdateContext) {
        if (disposed) return
        if (placementOwner.scene != context.scene) {
            diagnostic("scene waiting owner=${placementOwner.scene} update=${context.scene}")
            return
        }
        val content = surface ?: return
        fittedSceneRoot.enabled = active && page != LanternPage.HIDDEN && loading.ready
        partners.values.forEach { it.root.enabled = page != LanternPage.HIDDEN }
        if (!active || assets == null || loading.failed) return
        if (partyJob?.isActive != true && displayedParty != desiredParty) updateParty()
        if (!fit(content)) return
        val half = requireNotNull(viewport)
        placePanel(half)
        if (!loading.ready && partyJob?.isActive != true && displayedParty == desiredParty) {
            settled += context.deltaTime.coerceIn(0f, .1f)
            if (settled >= .35f) {
                // 外层变换提交后，以 identity owner 的最终边界独立核对再放行。
                val bounds = fittedSceneRoot.getVisualBounds(placementOwner, recursive = true, enabledOnly = false)
                val inside = bounds.min.x >= -half.x && bounds.max.x <= half.x &&
                    bounds.min.y >= -half.y && bounds.max.y <= plannedTop + .002f &&
                    bounds.min.z >= -half.z && bounds.max.z <= half.z
                if (inside) {
                    loading = LanternLoading(1f, ready = true)
                    Log.println(Log.INFO, TAG, "ready scene=${identity()} totalMs=${SystemClock.elapsedRealtime() - loadStarted} launchMs=${StartupClock.elapsed()} finalBounds=$bounds")
                } else diagnostic("fit outside finalBounds=$bounds half=$half")
            }
        }
        fittedSceneRoot.enabled = active && page != LanternPage.HIDDEN && loading.ready
        // 完整首页已启用并跨过首帧后才开始预热，不延长首页门禁。
        if (fittedSceneRoot.enabled) {
            visibleFrames++
            if (visibleFrames >= 2) com.example.fangkemeng.battle.BattleAssetPreloader.homeFrame(this, desiredParty)
        } else visibleFrames = 0
        if (page == LanternPage.HIDDEN) return
        applyFrame()
        if (!loading.ready || !playing) return
        val dt = context.deltaTime.coerceIn(0f, .1f)
        if (page == LanternPage.TITLE && fixedSeconds == null) elapsed = (elapsed + dt) % 10f
        if (page == LanternPage.CAMP || page == LanternPage.TITLE || page == LanternPage.ROUTE) {
            partners.values.forEach { it.update(dt) }
            lastMotionLog += dt
            if (lastMotionLog > 2f) {
                Log.i(TAG, "motion page=$page scene=${identity()} ${partners.values.joinToString(";") { it.evidence() }}")
                lastMotionLog = 0f
            }
        }
    }
    private fun diagnostic(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - diagnosticAt > 3000) {
            Log.i(TAG, "$message scene=${identity()}")
            diagnosticAt = now
        }
    }

    private fun updateParty() {
        val roads = assets?.roads ?: return
        val requested = desiredParty.toList()
        partyJob = scope?.launch {
            loading = LanternLoading(.94f)
            try {
                partners.keys.filter { it !in requested }.forEach { id -> partners.remove(id)?.close() }
                requested.forEachIndexed { slot, id ->
                    ensureActive()
                    val roadSlot = if (requested.size == 2) slot * 2 else slot
                    if (id !in partners) {
                        com.example.fangkemeng.battle.SpatialVoxelArt.warm(id)
                        if (id in desiredParty) partners[id] = CampWanderer(id, roadSlot, roads).also { world.addChild(it.root) }
                    }
                    // 两位伙伴用道路两端，三位时再启用中段。
                    partners[id]?.assign(roadSlot)
                    loading = LanternLoading(.94f + .04f * (slot + 1) / requested.size.coerceAtLeast(1))
                }
                displayedParty = requested
                Log.i(TAG, "party scene=${identity()} ids=${requested.joinToString()} instances=${partners.size}")
                // 几何到齐后重新测量，门禁由 ECS 在 fit 稳定后统一放行。
                viewport = null
                settled = 0f
                loading = LanternLoading(.98f)
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                Log.e(TAG, "出战伙伴加载失败", error)
                loading = LanternLoading(failed = true)
            }
        }
    }

    private fun clearScene() {
        partners.values.forEach(CampWanderer::close)
        partners.clear()
        displayedParty = null
        fittedSceneRoot.destroy(true)
        moving.clear()
        assets = null
        owned.asReversed().forEach(Resource::close)
        owned.clear()
        fittedSceneRoot = Entity()
        world = Entity()
        placementOwner.addChild(fittedSceneRoot)
        fittedSceneRoot.addChild(world)
        world.transform().setQuaternion(displayRotation)
        fittedSceneRoot.enabled = false
        frame = -1
    }
    override fun close() {
        disposed = true
        com.example.fangkemeng.battle.BattleAssetPreloader.releaseHome(this)
        job?.cancel()
        partyJob?.cancel()
        partners.values.forEach(CampWanderer::close)
        partners.clear()
        placementOwner.destroy(true)
        owned.asReversed().forEach(Resource::close)
        owned.clear()
        assets = null
        Log.i(TAG, "release scene=${identity()}")
    }
    private fun identity() = java.lang.System.identityHashCode(this)
    private companion object { const val TAG = "FangkemengLantern" }
}

internal class LanternSceneSystem : SpatialSystem() {
    override fun update(context: SceneUpdateContext) = scenes.forEach { it.update(context) }
    companion object {
        private val scenes = java.util.concurrent.CopyOnWriteArraySet<LanternScene>()
        @Synchronized fun add(scene: LanternScene) {
            if (scenes.isEmpty()) register(LanternSceneSystem::class.java)
            scenes.add(scene)
        }
        @Synchronized fun remove(scene: LanternScene) {
            scenes.remove(scene)
            if (scenes.isEmpty()) unregister(LanternSceneSystem::class.java)
        }
    }
}
