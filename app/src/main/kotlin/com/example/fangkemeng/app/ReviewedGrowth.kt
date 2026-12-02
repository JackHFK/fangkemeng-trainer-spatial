package com.example.fangkemeng.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.example.fangkemeng.R
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.Text

private enum class GrowthTab { TRAIN, UNLOCK }

/** 两张纸页共用同一框架；选人和扣费是两个独立动作。 */
@Composable
internal fun GrowthContent(profile: PlayerProfile, revision: Int,
    onTrain: (CreatureId, Int) -> Boolean, onRecruit: (ShopEntry) -> Boolean, onClose: () -> Unit,
) {
    var tab by remember { mutableStateOf(GrowthTab.TRAIN) }
    val all = remember { DemoData.availableSpecies() }
    val train = remember(revision, profile) { all.filter { profile.isUnlocked(it.creatureId) } }
    val unlock = remember(revision, profile) { all.sortedBy { profile.isUnlocked(it.creatureId) } }
    var trainee by remember { mutableStateOf(train.firstOrNull()?.creatureId) }
    var candidate by remember { mutableStateOf(unlock.firstOrNull()?.creatureId) }
    var feedback by remember { mutableStateOf("") }
    val trainScroll = rememberScrollState()
    val unlockScroll = rememberScrollState()
    val training = tab == GrowthTab.TRAIN
    val roster = if (training) train else unlock
    val selected = roster.firstOrNull { it.creatureId == if (training) trainee else candidate } ?: roster.firstOrNull()
    val stock = remember(revision, profile) { CampaignMap.partnerStock(profile).associateBy(ShopEntry::id) }

    BackHandler(enabled = LocalReviewInput.current, onBack = onClose)
    ReviewFrame { CampHeading("伙伴养成") }
    ReviewForeground {
        WorkbookPaper()
        BookAction("伙伴训练", rect(375, 250, 170, 54), { tab = GrowthTab.TRAIN; feedback = "" },
            highlighted = training, goldPlate = true, size = 23)
        BookAction("伙伴解锁", rect(563, 250, 170, 54), { tab = GrowthTab.UNLOCK; feedback = "" },
            highlighted = !training, goldPlate = true, size = 23)
        Box(rect(994, 254, 187, 46), contentAlignment = Alignment.CenterEnd) {
            Text("${profile.gold} 金币", color = ReviewInk.ink, fontSize = type(26), fontWeight = FontWeight.Bold)
        }
        Box(rect(362, 325, 392, 2).background(ReviewInk.muted))
        Box(rect(829, 325, 381, 2).background(ReviewInk.muted))
        Column(rect(369, 342, 377, 450).verticalScroll(if (training) trainScroll else unlockScroll),
            verticalArrangement = Arrangement.spacedBy(d(8))) {
            roster.forEach { species -> key(species.creatureId) {
                val active = species == selected
                BookOption(active, {
                    if (training) trainee = species.creatureId else candidate = species.creatureId
                    feedback = ""
                }, Modifier.fillMaxWidth().height(d(66))) {
                    if (active) ReviewPlate(ReviewTone.Gold, Modifier.fillMaxSize())
                    Row(Modifier.fillMaxWidth().padding(horizontal = d(18)), verticalAlignment = Alignment.CenterVertically) {
                        Text(species.name, modifier = Modifier.weight(1f), color = ReviewInk.ink,
                            fontSize = type(25), fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1)
                        if (!training && profile.isUnlocked(species.creatureId)) {
                            Text("已拥有", color = ReviewInk.muted, fontSize = type(17))
                        }
                    }
                }
            } }
        }
        if (selected != null) {
            val id = selected.creatureId
            val owned = profile.isUnlocked(id)
            val level = if (owned) profile.levelOf(id) else profile.recruitmentLevel
            Caption(selected.name, 844, 349, 31, ReviewInk.ink, bold = true)
            val entry = stock["partner:${id.name}"]
            val price = if (training) CreatureGrowth.trainingCost(level) else entry?.price?.takeUnless { owned }
            if (training) {
                val next = if (price == null) level else level + 1
                val oldHp = CreatureGrowth.maxHp(level)
                val nextHp = CreatureGrowth.maxHp(next)
                val gain = 100f * (CreatureGrowth.damageMultiplier(next) / CreatureGrowth.damageMultiplier(level) - 1f)
                GrowthStat("等级", if (price != null) "$level → $next" else "$level · 满级", 423)
                GrowthStat("生命", if (price != null) "$oldHp → $nextHp" else "$oldHp", 488)
                GrowthStat("招式伤害", if (price != null) "+%.1f%%".format(gain) else "已满级", 553)
            } else {
                GrowthStat("属性", selected.element.displayName, 423)
                GrowthStat("等级", "$level", 488)
                GrowthStat("生命", "${CreatureGrowth.maxHp(level)}", 553)
            }
            val message = feedback.ifEmpty {
                if (price != null && profile.gold < price) "还差 ${price - profile.gold} 金币" else ""
            }
            if (message.isNotEmpty()) Caption(message, 844, 663, 20, ReviewInk.ink, width = 352)
            val label = price?.let { "$it 金币" } ?: if (training) "已满级" else "已拥有"
            if (price != null && profile.gold >= price) {
                Action(label, 932, 720, 235, 64, {
                    feedback = if (training) {
                        if (onTrain(id, level)) "训练完成" else "报价有变或未保存，请重试。"
                    } else {
                        if (entry != null && onRecruit(entry)) "伙伴已解锁" else "未解锁，请重试。"
                    }
                }, ReviewTone.Gold, size = 26)
            } else DisabledSign(label, 932, 720, 235, 64, 26)
        }
        WorkbookClose("关闭伙伴养成", onClose)
    }
}

@Composable
private fun ReviewLayout.GrowthStat(label: String, value: String, y: Int) {
    Caption(label, 844, y, 22, ReviewInk.muted)
    Caption(value, 1040, y, 25, ReviewInk.ink, bold = true, width = 174)
}

/** 远征补给沿用既有货架；伙伴养成不再共用它的分页和图片。 */
@Composable
internal fun RouteSupply(stock: List<ShopEntry>, gold: Int, onBuy: (ShopEntry) -> Unit,
    onClose: () -> Unit, inventory: String, feedback: String,
) {
    var page by remember { mutableIntStateOf(0) }
    val entries = stock.sortedBy {
        when (it.id) { "potion" -> 0; "revive" -> 1; "relic:ENERGY_TANK" -> 2; else -> 3 }
    }
    val pages = (entries.size + 2) / 3
    val shelf = entries.drop(page * 3).take(3)
    ReviewFrame {
        ReviewPlate(ReviewTone.Dark, rect(90, 76, 1395, 786))
        CampHeading("补给站", wallet = "本局金币 $gold")
        CloseAt(1402, 96, "关闭补给站", onClose)
        Caption(feedback.ifBlank {
            if (shelf.isNotEmpty() && shelf.none { it.available && gold >= it.price }) "库存与持有状态" else "出售物资 · 不推进层数"
        }, 88, 211, 27, if (feedback.contains("重试")) ReviewInk.warning else ReviewInk.mint, true)
        ReviewPlate(ReviewTone.Dark, rect(91, 292, 1394, 444))
        shelf.forEachIndexed { index, entry ->
            val x = 140 + index * 466
            if (index > 0) Box(rect(x - 35, 349, 2, 347).background(ReviewInk.muted))
            val illustration = rect(x + 63, 339, 213, 183)
            if (entry.id == "potion") GameImage(R.drawable.review_potion, illustration, crop = false)
            else {
                val relic = entry.id.takeIf { it.startsWith("relic:") }?.removePrefix("relic:")?.let(Relic::of)
                RewardObject(relic, needsRescue = entry.id != "rest", modifier = illustration)
            }
            Column(rect(x + 21, 550, 290, 96), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(d(9))) {
                Text(entry.name, color = ReviewInk.cream, fontSize = type(32), fontWeight = FontWeight.Bold)
                Text(if (entry.available && gold < entry.price) "还差 ${entry.price - gold} 金币" else entry.description,
                    color = ReviewInk.mint, fontSize = type(21))
            }
            val label = if (entry.available) "${entry.price} 金币" else entry.unavailableReason
            if (entry.available && gold >= entry.price) Action(label, x + 21, 650, 290, 52, { onBuy(entry) },
                ReviewTone.Gold, size = 23)
            else DisabledSign(label, x + 21, 650, 290, 52, 23)
        }
        if (pages > 1) {
            if (page > 0) Action("上一页", 554, 789, 133, 45, { page-- }, size = 21)
            Caption("${page + 1} / $pages", 720, 793, 22, ReviewInk.mint)
            if (page + 1 < pages) Action("下一页", 814, 789, 133, 45, { page++ }, size = 21)
        }
        Caption(inventory, 1032, 806, 22, ReviewInk.mint, true)
    }
}
