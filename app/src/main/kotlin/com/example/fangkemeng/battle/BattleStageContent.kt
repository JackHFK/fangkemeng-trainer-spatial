package com.example.fangkemeng.battle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.example.fangkemeng.app.HOME_WINDOW_CONTAINER_ID
import com.example.fangkemeng.app.GameFrameSystem
import com.example.fangkemeng.app.SpatialFrameLoop
import com.example.fangkemeng.app.MinimizeHomeOnStageResume
import com.example.fangkemeng.app.GameNavigationState
import com.example.fangkemeng.app.HomeDestination
import com.example.fangkemeng.app.RunResultReason
import com.example.fangkemeng.model.PlayerState
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.example.fangkemeng.ui.FangkemengTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch

private const val PANEL_COMMAND = 2
private const val PANEL_ENEMY = 8
private const val PANEL_RESULT = 6
private const val PANEL_STATUS = 3
private const val PANEL_LEFT = 4
private const val ENEMY_PLATE_RISE_M = .12f
private val CommandPosition = Vector3(.208f, -.218f, -.71f)
// 选招留白只调整这块附件的高度；保留其它战斗状态的机位和命中面。
private val SelectCommandPosition = Vector3(.231f, -.282f, -.71f)
private val NoticeCommandPosition = Vector3(.223f, -.299f, -.71f)
private val FullCommandPosition = Vector3(.223f, -.265f, -.71f)

/** 战斗 Stage 内容：手部追踪 + 左手指令面板 + 头前提示 + 3D 场景。 */
@Composable
fun BattleStageContent(
    navigation: GameNavigationState = GameNavigationState,
    chargeAnchorOverride: ((Float) -> Vector3?)? = null,
    leftJointsOverride: (() -> Map<String, Vector3>?)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    // 已挂载的控制器保留到当次胜负反馈退出；恢复旧 Stage 时先检查业务入口。
    val controller = remember {
        PlayerState.profile.run.let { run ->
            if (run.active && run.pendingRewardNode == null && run.currentNode != null) BattleController() else null
        }
    }
    if (controller == null) {
        LaunchedEffect(Unit) {
            navigation.showDestination(if (PlayerState.profile.run.active) HomeDestination.Route else HomeDestination.Camp)
            navigator.restoreWindowContainer(HOME_WINDOW_CONTAINER_ID)
            navigator.closeStage()
        }
        return
    }
    MinimizeHomeOnStageResume()

    var leaving by remember { mutableStateOf(false) }
    val saveAndReturnToRoute: () -> Unit = {
        if (!leaving && controller.saveForExit()) {
            leaving = true
            scope.launch {
            navigation.showDestination(HomeDestination.Route)
            navigator.restoreWindowContainer(HOME_WINDOW_CONTAINER_ID)
            navigator.closeStage()
            }
        }
    }
    val leaveResult: () -> Unit = {
        if (!leaving && controller.retryBattleResult()) scope.launch {
            leaving = true
            navigation.showDestination(if (controller.resultPlayerWon) HomeDestination.Route else
                HomeDestination.RunResult(RunResultReason.DEFEATED))
            navigator.restoreWindowContainer(HOME_WINDOW_CONTAINER_ID)
            navigator.closeStage()
        }
    }

    val handProvider = remember { HandTrackingProvider() }
    val handData by handProvider.dataFlow.collectAsState(initial = HandTrackingData(null, null, 0L))

    val hmdProvider = remember { HMDTrackingProvider() }
    val hmdData by hmdProvider.dataFlow.collectAsState(
        initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L),
    )

    DisposableEffect(handProvider, hmdProvider) {
        handProvider.start()
        hmdProvider.start()
        onDispose {
            handProvider.stop()
            hmdProvider.stop()
        }
    }

    // 回合指令跟随左掌；提示与结算跟随视线，敌方名牌由角色位置锚定。
    val hmdAnchor = remember { Entity() }
    val leftAnchor = remember { Entity() }
    var leftAnchorReady by remember { mutableStateOf(false) }
    val enemyAnchor = remember { Entity() }
    val sceneRef = remember { arrayOfNulls<BattleScene>(1) }
    val loop = remember { SpatialFrameLoop() }
    val node = controller.currentNode

    DisposableEffect(loop) {
        GameFrameSystem.add(loop)
        onDispose {
            GameFrameSystem.remove(loop)
            sceneRef[0]?.dispose()
        }
    }

    val replayLeft = leftJointsOverride?.invoke()
    val leftTracked = replayLeft != null || handData.left != null
    val leftReady = leftTracked && leftAnchorReady
    val inTurn = controller.phase == GamePhase.BATTLE_TURN
    // 张手展开左手菜单；通知占用头前面板，失去左手追踪时也在头前提供指令。
    val showHeadPanel = controller.exitConfirmationVisible || controller.phase == GamePhase.ARENA_IDLE ||
        controller.phase == GamePhase.BATTLE_SETUP ||
        (inTurn && (!leftReady ||
            controller.charging || controller.resolving || controller.enemyReplacing))
    val showLeftPanel = !showHeadPanel && leftReady && inTurn &&
        (controller.leftMenuVisible || controller.switchMenuVisible)
    val showStatus = !showHeadPanel && !showLeftPanel && inTurn
    val needsFallbackThrow = handData.right == null
    val bagOpen = rememberBattleBag(controller, panelVisible = showHeadPanel || showLeftPanel)
    val commandPosition by rememberUpdatedState(when (controller.commandCardSize(needsFallbackThrow, bagOpen.value)) {
        CommandCardSize.Standard -> CommandPosition
        CommandCardSize.Select -> SelectCommandPosition
        CommandCardSize.Notice -> NoticeCommandPosition
        CommandCardSize.Full -> FullCommandPosition
    })

    val commandContent: @Composable () -> Unit = {
        BattleCommandPanel(
            controller = controller,
            onSelectMove = { controller.selectMove(it) },
            onOpenSwitch = { controller.openSwitchMenu() },
            onSwitchTo = { controller.switchMember(it) },
            onCloseSwitch = { controller.closeSwitchMenu() },
            onUsePotion = { controller.useFirstPotion() },
            onUseRevive = { controller.useRevive() },
            onAssist = { controller.triggerCompanionAssist() },
            onReturnToMap = saveAndReturnToRoute,
            onFallbackThrow = if (needsFallbackThrow) controller::throwBallFallback else null,
            bagOpen = bagOpen,
        )
    }

    val frameTick by rememberUpdatedState<(Float) -> Unit>({ dt ->
                hmdAnchor.components.get(TransformComponent::class.java)?.apply {
                    setPosition(hmdData.hmdPose.position)
                    setQuaternion(hmdData.hmdPose.rotation)
                }
                sceneRef[0]?.fangkemengHeadPosition(isPlayer = false)?.let { head ->
                    // 纸牌新增的厚边和落影需要留白，避免盖住模型顶部。
                    enemyAnchor.components.get(TransformComponent::class.java)?.apply {
                        setPosition(Vector3(head.x, head.y + ENEMY_PLATE_RISE_M, head.z + 0.35f))
                        setQuaternion(hmdData.hmdPose.rotation)
                    }
                }
                val right = HandJointMapper.rightJoints(handData)
                val left = replayLeft ?: HandJointMapper.leftJoints(handData)
                sceneRef[0]?.updateCompanionCat(dt, hmdData.hmdPose.position, hmdData.hmdPose.rotation)
                controller.tick(dt, right, left, chargeAnchorOverride)
                // 先更新手势，再读取当帧左掌坐标，避免使用上一帧位置或失追踪后的旧锚点。
                val leftPosition = controller.leftMenuAnchor()?.let { sceneRef[0]?.toContent(it) }
                val leftTransform = leftAnchor.components.get(TransformComponent::class.java)
                if (leftPosition != null && leftTransform != null) {
                    leftTransform.setPosition(leftPosition)
                    // 只借用头显朝向让面板正面可读；平移始终由左掌位置决定。
                    leftTransform.setQuaternion(hmdData.hmdPose.rotation)
                }
                leftAnchorReady = leftPosition != null && leftTransform != null
                sceneRef[0]?.updateCompanionTouch(dt, right, left)
    })

    FangkemengTheme {
        SpatialView(
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectSpatialTapGesture(context, TargetEntity.any()) { }
            },
            attachments = {
                AttachmentPanel(PANEL_COMMAND) {
                    if (showHeadPanel) commandContent()
                }
                AttachmentPanel(PANEL_STATUS) {
                    if (showStatus) BattleStatusStrip(controller)
                }
                AttachmentPanel(PANEL_LEFT) {
                    if (showLeftPanel) commandContent()
                }
                AttachmentPanel(PANEL_ENEMY) {
                    // E16 仍在当前擂台；有存活对手时保留其实际名牌。
                    if (controller.enemyHp > 0 && (inTurn ||
                        (controller.phase == GamePhase.RESULT && controller.resultSaveFailed))) {
                        EnemyPlate(controller)
                    }
                }
                AttachmentPanel(PANEL_RESULT) {
                    if (controller.phase == GamePhase.RESULT) {
                        ResultOverlay(
                            playerWon = controller.resultPlayerWon,
                            saveFailed = controller.resultSaveFailed,
                            onExit = leaveResult,
                        )
                    }
                }
            },
        ) { content, attachments ->
            content.addEntity(hmdAnchor)
            content.addEntity(leftAnchor)
            content.addEntity(enemyAnchor)

            val enteredAt = android.os.SystemClock.elapsedRealtime()
            val scene = BattleScene(content, node)
            val constructedAt = android.os.SystemClock.elapsedRealtime()
            sceneRef[0] = scene
            controller.attachScene(scene)
            scope.launch {
                scene.setupStaticScene()
                scene.buildSelectedStage()
                android.util.Log.println(android.util.Log.INFO, "FangkemengPreload",
                    "stageStatic node=${node.index} constructMs=${constructedAt - enteredAt} " +
                        "setupMs=${android.os.SystemClock.elapsedRealtime() - constructedAt} " +
                        "totalMs=${android.os.SystemClock.elapsedRealtime() - enteredAt}")
                // 关卡固定对手：进入即刷新对手，玩家只需投球开战。
                controller.chooseNpcOpponent()
                controller.resumeBattleIfSaved()
            }

            val placed = mutableSetOf<Int>()
            fun placeHead(id: Int, local: Vector3, scaleBy: Float = 1f): Entity? {
                if (id in placed) return null
                return attachments.entity(id)?.let { panel ->
                    val slot = Entity().apply {
                        components.get(TransformComponent::class.java)?.apply {
                            setPosition(local)
                            if (scaleBy != 1f) scaleBy(scaleBy)
                        }
                        addChild(panel)
                    }
                    hmdAnchor.addChild(slot)
                    placed += id
                    slot
                }
            }
            var commandSlot: Entity? = null
            var lastCommandPosition: Vector3? = null
            // 头前通知保留右下阅读区，回合菜单单独挂到左掌锚点。
            fun bindPanels() {
            val position = commandPosition
            if (position != lastCommandPosition) {
                // 通知、投球、施法和离场共用原附件，返回选招时恢复原位置。
                val attached = commandSlot
                if (attached == null) commandSlot = placeHead(PANEL_COMMAND, position, .50f)
                else attached.components.get(TransformComponent::class.java)?.setPosition(position)
                if (commandSlot != null) lastCommandPosition = position
            }
            placeHead(PANEL_STATUS, Vector3(.237f, -.319f, -.71f), .50f)
            placeHead(PANEL_RESULT, Vector3(.300f, -.332f, -.78f), .60f)
            if (PANEL_LEFT !in placed) attachments.entity(PANEL_LEFT)?.let { panel ->
                val slot = Entity().apply {
                    components.get(TransformComponent::class.java)?.scaleBy(.50f)
                    addChild(panel)
                }
                leftAnchor.addChild(slot)
                placed += PANEL_LEFT
            }
            if (PANEL_ENEMY !in placed) attachments.entity(PANEL_ENEMY)?.let { panel ->
                val slot = Entity().apply {
                    components.get(TransformComponent::class.java)?.scaleBy(3.0f)
                    addChild(panel)
                }
                enemyAnchor.addChild(slot)
                placed += PANEL_ENEMY
            }
            }
            loop.attach(hmdAnchor) {
                bindPanels()
                frameTick(it)
            }
        }
    }
}
