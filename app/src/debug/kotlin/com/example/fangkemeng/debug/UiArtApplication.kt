package com.example.fangkemeng.debug

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.fangkemeng.app.*
import com.example.fangkemeng.battle.*
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.FangkemengTheme
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.core.math.Vector3
import kotlin.math.sin

/** 仅调试构建可用；正常启动仍运行真实主窗口与 Stage。 */
class UiArtApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.example.fangkemeng.app.StartupClock.begin()
        UiArtFixtures.restoreSaveSlot(this)
        SkillPrimitives.init(this)
        SpatialVoxelArt.init(this)
        VoxelAudit.init(this)
        PlayerState.reload()
        GameNavigationState.resetForLaunch()
        launch {
            DefaultWindowContainer {
                val sample = UiArtFixtures.sample
                key(UiArtFixtures.generation) {
                    if (sample?.name == "voxel-audit") VoxelAuditDoor()
                    else if (sample == null) HomeRoot()
                    else UiArtGallery(sample)
                }
            }
            Stage(id = BATTLE_STAGE_ID) {
                BattleStageContent(chargeAnchorOverride = UiArtFixtures.chargeAnchorOverride,
                    leftJointsOverride = { UiArtFixtures.leftJoints })
            }
            Stage(id = VOXEL_AUDIT_STAGE) { VoxelAuditStage() }
        }
    }
}

/** 通过 adb 广播选择样本，业务动作写到独立 SharedPreferences。 */
class UiArtReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.example.fangkemeng.UI_ART") return
        val name = intent.getStringExtra("state") ?: return
        if(name.startsWith("voxel-case:")) {
            VoxelAudit.pending.set(name.substringAfter(':'))
            return
        }
        runCatching { UiArtFixtures.select(context, name) }
            .onSuccess { Log.i("UiArtFixture", "state=$name generation=${UiArtFixtures.generation}") }
            .onFailure { Log.e("UiArtFixture", "state=$name failed", it) }
    }
}

internal data class UiArtSample(val name: String, val controller: BattleController? = null)

internal object UiArtFixtures {
    private const val CONTROL = "fangkemeng.debug-slot"
    private const val SLOT_KEY = "slot"
    private val slotPattern = Regex("redesign-[a-z0-9-]{1,42}")
    private val retreatSlotPattern = Regex("redesign-abandon-(pending-)?([0-9]{1,3})-[0-9]{1,11}")
    private val chargeSlotPattern = Regex("redesign-resume-charge(full|exact)-[0-9]{1,11}")
    private val hudSlotPattern = Regex("redesign-hud-[0-9]{1,11}")
    private var replayedLeft by mutableStateOf<Map<String, Vector3>?>(null)
    val leftJoints get() = replayedLeft.takeIf { isolatedSlot?.matches(hudSlotPattern) == true }
    // 模拟器没有可用手时，把可复现轨迹喂给实际蓄力跟踪器；只作用于专用隔离档。
    val chargeAnchorOverride: ((Float) -> Vector3?)?
        get() = if (isolatedSlot?.matches(chargeSlotPattern) == true) {
            { elapsed -> Vector3(.16f * sin(10f * elapsed), .92f, -.52f) }
        } else null
    private var isolatedSlot: String? = null
    private var rejectNextCommit = false
    var sample by mutableStateOf<UiArtSample?>(null)
        private set
    var generation by mutableStateOf(0)
        private set
    private fun controls(context: Context) = context.getSharedPreferences(CONTROL, Context.MODE_PRIVATE)

    fun restoreSaveSlot(context: Context) {
        val slot = controls(context).getString(SLOT_KEY, null)?.takeIf(slotPattern::matches)
        isolatedSlot = slot
        if (slot == null) SaveStore.init(context) else bindSlot(context, slot)
    }

    private fun bindSlot(context: Context, slot: String) {
        SaveStore.init(context, slot) { preferences ->
            object : SharedPreferences by preferences {
                override fun edit(): SharedPreferences.Editor {
                    val editor = preferences.edit()
                    return object : SharedPreferences.Editor by editor {
                        override fun commit(): Boolean {
                            if (rejectNextCommit) {
                                rejectNextCommit = false
                                return false
                            }
                            return editor.commit()
                        }
                    }
                }
            }
        }
    }

    fun select(context: Context, name: String) {
        if (name.startsWith("flow-hud-hand:")) {
            check(isolatedSlot?.matches(hudSlotPattern) == true)
            // 夹具只替换关节输入，姿态判定和去抖仍走实际游戏代码。
            val extension = when (name.substringAfter(':')) {
                "fist" -> .05f
                "open" -> .155f
                else -> error("未知左手姿态")
            }
            val wrist = Vector3(-.30f, .92f, -.40f)
            replayedLeft = mapOf(
                "WRIST" to wrist,
                "INDEX_TIP" to Vector3(wrist.x - .024f, wrist.y + extension, wrist.z),
                "MIDDLE_TIP" to Vector3(wrist.x - .008f, wrist.y + extension, wrist.z),
                "RING_TIP" to Vector3(wrist.x + .008f, wrist.y + extension, wrist.z),
                "LITTLE_TIP" to Vector3(wrist.x + .024f, wrist.y + extension, wrist.z),
            )
            return
        }
        if (name.startsWith("flow-abandon-balance:")) {
            check(isolatedSlot?.matches(retreatSlotPattern) == true && GameNavigationState.destination == HomeDestination.Camp)
            val gold = name.substringAfter(':').toInt().also { require(it in 0..999) }
            check(PlayerState.transact {
                if (!it.run.active) return@transact false
                it.run = it.run.copy(gold = gold)
                true
            })
            return
        }
        if (name == "flow-fail-next-write") {
            check(isolatedSlot != null)
            rejectNextCommit = true
            return
        }
        if (name == "flow-stale-training") {
            check(isolatedSlot?.startsWith("redesign-growth-") == true &&
                GameNavigationState.destination is HomeDestination.Preparation)
            val player = PlayerState.profile
            val id = CreatureId.SEED_CUB
            check(!player.run.active && player.isUnlocked(id) && player.levelOf(id) < CreatureGrowth.MAX_LEVEL)
            // 模拟报价已显示、底层等级刚变化的窗口；保留旧画面，下一次训练仍走生产事务。
            val revisedLevels = player.levels.toMutableMap().apply { put(id, player.levelOf(id) + 1) }
            check(SaveStore.save(player.copy(levels = revisedLevels)))
            player.levels.putAll(revisedLevels)
            return
        }
        if (name.startsWith("flow-slot:")) {
            val (_, slot, case) = name.split(':', limit = 3)
            check(slotPattern.matches(slot))
            val prefs = context.getSharedPreferences(slot, Context.MODE_PRIVATE)
            check(controls(context).edit().putString(SLOT_KEY, slot).commit())
            isolatedSlot = slot
            replayedLeft = null
            rejectNextCommit = false
            bindSlot(context, slot)
            if (prefs.all.isEmpty()) when (case) {
                "fresh" -> Unit
                "abandon" -> {
                    val match = requireNotNull(retreatSlotPattern.matchEntire(slot))
                    val player = PlayerProfile(gold = 480, potions = 2, revives = 1, run = RunState(seed = 96))
                    check(CampaignFlow.beginRun(player))
                    val run = player.run.copy(gold = match.groupValues[2].toInt(),
                        relics = listOf(Relic.ENERGY_TANK.id))
                    player.run = if (match.groupValues[1].isNotEmpty()) {
                        val pending = run.copy(path = listOf(1), selectedNode = null, pendingRewardNode = 1)
                        pending.copy(rewardChoices = CampaignMap.rewards(pending, 1))
                    } else run.copy(battle = SavedBattle.capture(
                        run.newBattle(player, requireNotNull(run.currentNode)), 2, false))
                    check(SaveStore.save(player))
                }
                "legacy" -> check(prefs.edit().putInt("runGold", 247)
                    .putString("party", "water_turtle,seed_cub,bird").putString("levels", "water_turtle:12").commit())
                "legacyreward" -> check(prefs.edit().putInt("runGold", 247)
                    .putString("runId", "legacy-paid").putInt("runLayer", 4)
                    .putInt("pendingRewardNode", 3).putString("rewardRelic", Relic.ENERGY_TANK.id)
                    .putString("runRelics", Relic.FIRST_MOVE.id)
                    .putString("party", "water_turtle,seed_cub,bird").putString("levels", "water_turtle:12").commit())
                "legacy2" -> check(prefs.edit().putInt("runSchema", 2).putInt("walletGold", 317)
                    .putString("runState", RunCodec.encode(RunState(seed = 96))).commit())
                "legacy2reward" -> {
                    val run = RunState(seed = 96, id = "legacy-branch-payout", phase = RunPhase.RUNNING,
                        path = listOf(1, 21, 30), gold = 103, pendingRewardNode = 30,
                        hp = DemoData.defaultParty.associateWith { if (it == CreatureId.SEED_CUB) 0 else 60 })
                    val legacyNodes = run.nodes.map { if (it.index == 21) it.copy(next = listOf(30, 31, 32)) else it }
                    val frozen = CampaignMap.rewards(run, 30).reversed()
                    check(prefs.edit().putInt("runSchema", 2).putInt("walletGold", 317).putString("runState",
                        RunCodec.encode(run.copy(nodes = legacyNodes, rewardChoices = frozen))).commit())
                }
                "unreadable" -> check(prefs.edit().putInt("runSchema", 3).putString("runState", "corrupt").commit())
                "invalid-party" -> check(SaveStore.save(PlayerProfile(party = mutableListOf())))
                "growth" -> check(SaveStore.save(PlayerProfile(gold = 480)))
                "reward", "replacement", "boss-reward", "supply", "fork", "resume" -> {
                    val player = PlayerProfile(run = RunState(seed = 96))
                    check(CampaignFlow.beginRun(player))
                    val run = player.run
                    val mid = listOf(1, 20, 30, 40)
                    player.run = when (case) {
                        "resume" -> run.copy(battle = SavedBattle.capture(run.newBattle(player, requireNotNull(run.currentNode)), 2, false))
                        "supply" -> run.copy(path = mid, selectedNode = null, gold = 240,
                            hp = run.hp.mapValues { it.value - 18 })
                        "fork" -> run.copy(path = listOf(1), selectedNode = null)
                        else -> {
                            val path = if (case == "boss-reward") mid + listOf(50, 60, 70) else listOf(1)
                            val pending = run.copy(path = path, selectedNode = null, gold = 40,
                                hp = run.hp + (CreatureId.SEED_CUB to 0), pendingRewardNode = path.last(),
                                relics = if (case == "replacement") Relic.entries.take(3).map { it.id } else emptyList())
                            pending.copy(rewardChoices = CampaignMap.rewards(pending, path.last()))
                        }
                    }
                    check(SaveStore.save(player))
                }
                else -> error("未知夹具：$case")
            }
            PlayerState.reload()
            GameNavigationState.resetForLaunch()
            sample = null
            generation++
            return
        }
        if (name == "off") {
            check(controls(context).edit().remove(SLOT_KEY).commit())
            rejectNextCommit = false
            replayedLeft = null
            restoreSaveSlot(context)
            PlayerState.reload()
            GameNavigationState.resetForLaunch()
            sample = null
            generation++
            return
        }
        if (name == "voxel-audit") {
            // 动作审查只切换调试入口，保留当前存档及指针，不创建美术夹具档。
            sample = UiArtSample(name)
            generation++
            return
        }
        isolatedSlot = null
        SaveStore.init(context, "ui-art-fixtures")
        val profile = PlayerProfile(gold = 480, run = RunState(seed = 96), potions = 2, revives = 1)
        if (name == "party" || name == "training") {
            profile.unlocked.addAll(CreatureId.entries)
            CreatureId.entries.forEach { profile.levels[it] = 10 }
        }
        if (name in setOf("camp-continue", "locked", "route", "route-early", "reward", "replacement",
                "supply", "abandon", "stage-resume") || name.startsWith("battle-")) {
            check(CampaignFlow.beginRun(profile))
        }
        val midPath = listOf(1, 20, 30, 40)
        if (name in setOf("route", "supply", "abandon")) profile.run = profile.run.copy(
            path = midPath, selectedNode = null, gold = 240,
            hp = profile.run.hp.mapValues { it.value - 18 }, relics = Relic.entries.take(2).map { it.id })
        if (name in setOf("reward", "replacement")) {
            profile.run = profile.run.copy(path = listOf(1), selectedNode = null, gold = 40,
                pendingRewardNode = 1,
                relics = if (name == "replacement") Relic.entries.take(3).map { it.id } else emptyList())
            profile.run = profile.run.copy(rewardChoices = CampaignMap.rewards(profile.run, 1))
        }
        if (name.startsWith("result-")) {
            profile.run = profile.run.copy(path = if (name == "result-win") midPath + listOf(50, 60, 70) else midPath,
                phase = when (name) {
                    "result-win" -> RunPhase.WON
                    "result-abandon" -> RunPhase.ABANDONED
                    else -> RunPhase.LOST
                },
                settledGold = 240, gold = 0)
            profile.gold += 240
        }
        PlayerState.profile = profile
        if (name == "stage-resume") {
            val battle = profile.run.newBattle(profile, requireNotNull(profile.run.currentNode))
            profile.run = profile.run.copy(battle = SavedBattle.capture(battle, 0, false))
        }
        check(SaveStore.save(profile))
        PlayerState.reload()
        val controller = if (name.startsWith("battle-")) battleFixture(name, profile) else null
        GameNavigationState.showDestination(when (name) {
            "preparation" -> HomeDestination.Preparation(PreparationPurpose.START_CHALLENGE)
            "management", "locked", "party" -> HomeDestination.Preparation(PreparationPurpose.MANAGE_PARTNERS)
            "training", "recruit" -> HomeDestination.Growth
            "route", "route-early", "stage-resume", "reward", "replacement", "supply" -> HomeDestination.Route
            "result-win" -> HomeDestination.RunResult(RunResultReason.CLEARED)
            "result-loss" -> HomeDestination.RunResult(RunResultReason.DEFEATED)
            "result-abandon" -> HomeDestination.RunResult(RunResultReason.ABANDONED)
            else -> HomeDestination.Camp
        })
        sample = if (name in setOf("camp", "camp-continue", "preparation", "management", "locked",
                "party", "training", "recruit", "reward", "replacement", "supply",
                "route", "route-early", "stage-resume", "result-win", "result-loss", "result-abandon")) null
            else UiArtSample(name, controller)
        generation++
    }

    private fun battleFixture(name: String, profile: PlayerProfile): BattleController {
        val setup = name == "battle-setup"
        if (!setup) {
            val battle = profile.run.newBattle(profile, requireNotNull(profile.run.currentNode))
            if (name == "battle-force") battle.playerTeam[0].hp = 0
            else battle.playerTeam[0].hp -= 20
            profile.run = profile.run.copy(battle = SavedBattle.capture(battle, 0, false,
                if (name == "battle-items") 1f else 0f))
        }
        val controller = BattleController()
        controller.chooseNpcOpponent()
        if (!setup) controller.resumeBattleIfSaved()
        when (name) {
            "battle-switch" -> controller.openSwitchMenu()
            "battle-empty" -> controller.items.clear()
            "battle-exit" -> controller.requestExitBattle()
            "battle-charge" -> {
                controller.selectMove(controller.playerMoves().first())
                setState(controller, "chargeProgress", .68f)
            }
            "battle-wait" -> setState(controller, "resolving", true)
        }
        return controller
    }

    /** 少数仅由真手势/逐帧演出产生的字段只在调试源集中构造。 */
    private fun setState(controller: BattleController, name: String, value: Any) {
        val field = BattleController::class.java.getDeclaredField(name + "\$delegate").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(controller) as MutableState<Any>).value = value
    }
}

/** 展示生产组件本身，样本只证明界面分支；空间锚点另走真实 Stage。 */
@Composable
private fun UiArtGallery(sample: UiArtSample) {
    val profile = PlayerState.profile
    var closed by remember { mutableStateOf(false) }
    FangkemengTheme {
        Box(Modifier.fillMaxSize()) {
            if (!closed) when (sample.name) {
                "help" -> HelpSheet { closed = true }
                "title-spatial" -> SpatialTitleProbe(null)
                "abandon" -> RetreatSheet(CampaignFlow.quoteRetreat(profile.run), null,
                    { closed = true }, { closed = true })
                "battle-win", "battle-loss" -> Box(Modifier.align(Alignment.Center)) {
                    ResultOverlay(playerWon = sample.name == "battle-win") { closed = true }
                }
                else -> if (sample.name.startsWith("title-spatial:")) {
                    SpatialTitleProbe(sample.name.substringAfter(':').toFloatOrNull()?.coerceIn(0f, 10f))
                } else sample.controller?.let { controller ->
                    Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        EnemyPlate(controller)
                        if (sample.name == "battle-status") BattleStatusStrip(controller)
                        else BattleCommandPanel(controller, controller::selectMove, controller::openSwitchMenu,
                            controller::switchMember, controller::closeSwitchMenu, controller::useFirstPotion,
                            controller::useRevive, controller::triggerCompanionAssist,
                            bagOpen = rememberBattleBag(controller, initiallyOpen = sample.name in setOf("battle-items", "battle-empty")),
                            onReturnToMap = { closed = true })
                    }
                }
            }
        }
    }
}
