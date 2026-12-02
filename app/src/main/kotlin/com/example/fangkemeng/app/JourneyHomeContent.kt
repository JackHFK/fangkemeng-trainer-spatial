package com.example.fangkemeng.app

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.fangkemeng.R
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.FangVoxel
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text

internal enum class RouteEntryResult { Opening, Rejected, Ignored }

/** C01–C16：地图、摊位与奖台各自占满同一主窗口，不叠出第二个空间窗。 */
@Composable
internal fun JourneyHomeContent(
    profile: PlayerProfile, stateRevision: Int, onEnterBattle: (MapNode) -> RouteEntryResult,
    onClaimReward: (String, Int, String, String?) -> Boolean,
    onPurchaseSupply: (ShopEntry) -> Boolean, onReturnToCamp: () -> Unit,
) {
    var supplies by remember { mutableStateOf(false) }
    var shopFeedback by remember { mutableStateOf("") }
    val run = remember(stateRevision, profile.run) { profile.run }
    var focused by remember(run.id, run.path, run.selectedNode, run.pendingRewardNode) {
        mutableStateOf(run.selectedNode ?: run.availableNodes.singleOrNull()?.index)
    }
    // 失败只属于这一次预选；重新指向、锁关或更换节点都不能带走旧提示。
    var rejected by remember(run.id, run.path, run.selectedNode, run.pendingRewardNode, focused) { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val rewards = run.pendingRewardNode != null && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    var lastReward by remember { mutableStateOf<RunState?>(null) }
    SideEffect { if (rewards) lastReward = run }
    ReviewScreens(rewards) { showRewards ->
      if (showRewards) {
        (if (rewards) run else lastReward)?.let { ReviewedRewards(it, onClaimReward, onReturnToCamp) }
      } else {
        val closeSupply = { supplies = false; shopFeedback = "" }
        ReviewPopup(Unit.takeIf { supplies && run.shopAvailable }, onClose = closeSupply) {
          RouteSupply(CampaignMap.supplyStock(profile), run.gold, { entry ->
            shopFeedback = if (onPurchaseSupply(entry)) "${entry.name}已购入" else "未购买，请重试。"
          }, onClose = closeSupply,
            inventory = "伤药 ${profile.potions} · 复活符 ${profile.revives} · 遗物 ${run.relics.size}/3",
            feedback = shopFeedback)
        }
        ReviewFrame {
            val node = focused?.let(run::node)
            CampHeading("挑战路线")
            StatusStrip("金币 ${run.gold}   ·   伤药 ${profile.potions}   ·   复活符 ${profile.revives}   ·   遗物 ${run.relics.size}/3")
            MotionGroup {
                ReviewedRouteNodes(run, focused) { if (it.index != focused) focused = it.index }
            }
            if (run.shopAvailable) MotionGroup(1, move = 32) {
                Action("补给站", 786, 455, 179, 62, { supplies = true })
            }
            val firstAction = if (run.shopAvailable) 2 else 1
            MotionGroup(firstAction, move = 32) { Action("返回营地", 993, 455, 189, 62, onReturnToCamp) }
            MotionGroup(firstAction + 1, move = 32) {
            if (node != null && node in run.availableNodes) {
                Action("挑战", 1210, 455, 232, 62, {
                        when (onEnterBattle(node)) {
                            RouteEntryResult.Rejected -> rejected = true
                            RouteEntryResult.Opening -> rejected = false
                            RouteEntryResult.Ignored -> Unit
                        }
                    }, ReviewTone.Gold, size = 23)
            } else {
                DisabledSign("挑战", 1210, 455, 232, 62, 23)
            }
            if (rejected) Caption("未确认该节点，请重试。", 1210, 524, 19, ReviewInk.warning, width = 232)
            }
        }
      }
    }
}

private fun nodeX(node: MapNode): Int = when (node.depth) {
    1 -> 222; 2 -> 415; 3 -> 608; 4 -> 800; 5 -> 992; 6 -> 1185; else -> 1378
}

private fun nodeY(node: MapNode): Int = 309 + 52 * node.lane

@Composable
private fun ReviewLayout.ReviewedRouteNodes(run: RunState, focused: Int?, onFocus: (MapNode) -> Unit) {
    val legal = run.availableNodes.map { it.index }.toSet()
    val walked = run.path.zipWithNext().toSet()
    Canvas(rect(0, 0, 1600, 900)) {
        fun anchor(node: MapNode) = Offset(d(nodeX(node)).toPx(), d(nodeY(node)).toPx())
        run.nodes.forEach { a ->
            a.next.mapNotNull(run::node).forEach { b ->
                val accessible = (a.index to b.index) in walked ||
                    (a.index == run.path.lastOrNull() && b.index in legal)
                drawLine(ReviewInk.dark, anchor(a), anchor(b), d(6).toPx())
                drawLine(when {
                    accessible && focused == b.index -> ReviewInk.gold
                    accessible -> Color(0xFF79AE84) // design-style: fixed-figma-color R5 地图已走与可达连线
                    else -> Color(0xFF426D5B) // design-style: fixed-figma-color R5 地图锁定虚线
                }, anchor(a), anchor(b), d(3).toPx(), pathEffect = if (accessible) null
                    else PathEffect.dashPathEffect(floatArrayOf(d(10).toPx(), d(7).toPx())))
            }
        }
    }
    val widths = run.nodes.groupingBy { it.depth }.eachCount()
    run.nodes.forEach { node ->
        val x = nodeX(node)
        val y = nodeY(node)
        val done = node.index in run.path
        val now = node.index == focused
        val open = node.index in legal
        val branch = if (widths[node.depth] == 1) "" else " · 岔路 ${node.lane + 2}"
        val state = when {
            done -> "已胜"
            now && run.battle != null -> "可续战"
            now -> "已指向"
            open -> node.type.displayName
            else -> "未开放"
        }
        val tone = when { now -> ReviewTone.Gold; done -> ReviewTone.Live; open -> ReviewTone.Jade; else -> ReviewTone.Dark }
        ReviewPlate(tone, rect(x - 52, y - 22, 104, 44))
        // 成组地标保留层序，透明连线只在徽记之间相接。
        GameImage(when (node.type) {
            NodeType.BATTLE -> R.drawable.map_arena
            NodeType.ELITE -> R.drawable.map_gate
            NodeType.BOSS -> R.drawable.map_tower
        }, rect(x - 45, y - 17, 44, 34), crop = false)
        Box(rect(x - 2, y - 22, 48, 44), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!done && !open) GameLock(Modifier.size(d(16)).padding(end = d(4)), ReviewInk.cream)
                Text(if (done) "已过" else "${node.depth}", fontSize = type(17), color = tone.ink,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        val label = "第 ${node.depth} 层 ${node.title}$branch · $state"
        val target = rect(x - 52, y - 22, 104, 44)
        if (open) {
            Button({ onFocus(node) }, modifier = target.semantics { contentDescription = label },
                contentPadding = PaddingValues(d(0)),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = tone.ink)) {}
        } else {
            Spacer(target.semantics { contentDescription = label; disabled() })
        }
    }
}

@Composable
internal fun ReviewedRewards(run: RunState, onPick: (String, Int, String, String?) -> Boolean,
    onReturn: () -> Unit) {
    val rewardNode = run.pendingRewardNode ?: return
    var replacement by remember(run.id, rewardNode) { mutableStateOf<RewardChoice?>(null) }
    val reveal = remember(run.id, rewardNode) { Animatable(0f) }
    LaunchedEffect(reveal) { reveal.animateTo(1f, tween(700)) }
    val revealing by remember(reveal) { derivedStateOf { reveal.value < .65f } }
    val rewardGold = run.node(rewardNode)?.rewardGold ?: 0
    val paid = if (run.pendingRewardPaidToWallet) "胜利金币已计入营地钱包" else "金币 +$rewardGold"
    val selected = replacement
    // 失败留在对应的候选或替换页；退出当前选择不带走旧提示。
    var failedChoice by remember(run.id, rewardNode, selected?.id) { mutableStateOf<String?>(null) }
    ReviewFrame { CampHeading("战后奖励", "第 ${run.completedCount} 层已胜", "本局金币 ${run.gold}") }
    ReviewForeground {
        if (revealing) {
            RewardReveal(paid)
        } else {
            ReviewPlate(ReviewTone.Dark, rect(86, 226, 574, 47))
            Caption("$paid   ·   三选一", 104, 235, 23)
            if (failedChoice != null && selected == null) {
                GameImage(R.drawable.review_reward_write_failed, rect(88, 279, 578, 58), crop = false)
                Caption("奖励未领取，请检查选择后重试。", 110, 293, 23, ReviewInk.warning, width = 544)
            }
            run.rewardChoices.forEachIndexed { index, option ->
                val x = 298 + index * 505
                RewardObject(option.relicId?.let(Relic::of), run.hp.values.any { it <= 0 },
                    rect(x - 108, 368, 216, 209))
                GameImage(R.drawable.review_reward_paper, rect(x - 171, 625, 342, 134), crop = false)
                Caption(option.name, x - 133, 648, 27, ReviewInk.ink, true)
                Caption(option.description, x - 132, 687, 20, ReviewInk.muted, width = 272)
                val highlight = failedChoice?.let { it == option.id } ?: (index == 1)
                RewardAction("领取", "${option.name} · 领取", x - 133, 758, 266, 55, 23,
                    if (highlight) R.drawable.review_reward_pick_highlight else R.drawable.review_reward_pick,
                    if (highlight) ReviewInk.ink else ReviewInk.cream) {
                    if (option.relicId != null && run.relics.size >= Relic.MAX_EQUIPPED) {
                        replacement = option
                    } else {
                        failedChoice = if (onPick(run.id, rewardNode, option.id, null)) null else option.id
                    }
                }
            }
            RewardAction("返回营地", "返回营地", 87, 833, 240, 44, 22, R.drawable.review_reward_return, onClick = onReturn)
        }
        ReviewPopup(selected, onClose = { replacement = null }) { incoming ->
        ReviewPlate(ReviewTone.Dark, rect(295, 224, 1010, 452))
        CloseAt(1228, 238, "关闭遗物替换") { replacement = null }
        DisplayTitle("替换遗物", 251, 42)
        CenterCaption("新遗物 · ${incoming.name}", 311, 26)
        CenterCaption(incoming.description, 356, 22, ReviewInk.mint, width = 790)
        run.relics.mapNotNull(Relic::of).forEachIndexed { index, relic ->
            val x = 397 + index * 283
            RewardObject(relic, false, rect(x + 55, 406, 110, 112))
            Action("替换${relic.displayName}", x, 540, 220, 55, {
                if (replacement == incoming) {
                    if (onPick(run.id, rewardNode, incoming.id, relic.id)) replacement = null
                    else failedChoice = relic.id
                }
            }, if (failedChoice == relic.id) ReviewTone.Gold else ReviewTone.Jade, size = 20)
        }
            if (failedChoice != null) CenterCaption("奖励未领取，请检查选择后重试。", 614, 23, ReviewInk.warning)
        }
    }
}

@Composable
private fun ReviewLayout.RewardAction(label: String, spoken: String, x: Int, y: Int, w: Int, h: Int, font: Int,
    @DrawableRes art: Int, ink: Color = ReviewInk.cream, onClick: () -> Unit) {
    GameImage(art, rect(x - 16, y - 10, w + 32, h + 32), crop = false)
    Button(onClick, modifier = rect(x, y, w, h), shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = ink)) {
        Text(label, Modifier.clearAndSetSemantics { text = AnnotatedString(spoken) },
            color = ink, fontSize = type(font), maxLines = 1)
    }
}

@Composable
private fun ReviewLayout.RewardReveal(paid: String) {
    // 宝箱保持原图比例，阴影落在中间石座。
    GameImage(R.drawable.review_reveal_chest, rect(492, 219, 634, 616), crop = false)
    Box(rect(460, 725, 680, 48), contentAlignment = Alignment.Center) {
        val shadow = with(LocalDensity.current) { d(3).toPx() }
        Text(paid, color = ReviewInk.cream, fontSize = type(38), maxLines = 1,
            style = TextStyle(fontFamily = FangVoxel, shadow = Shadow(ReviewInk.ink, Offset(0f, shadow / 2), shadow)))
    }
}
