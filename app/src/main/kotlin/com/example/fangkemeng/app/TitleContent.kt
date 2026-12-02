package com.example.fangkemeng.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.fangkemeng.R
import com.example.fangkemeng.model.SaveEntry
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.Text

/** 顶部居中控件与下方原生营地组成完整首页；无整屏背景图。 */
@Composable
internal fun TitleContent(
    entry: SaveEntry,
    onEnter: (create: Boolean) -> Boolean,
    onRetry: () -> Unit,
    onStart: (String?) -> Boolean,
    onOpenGrowth: () -> Boolean,
) {
    var help by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var replaceRun by remember { mutableStateOf<String?>(null) }
    var restartFailed by remember(replaceRun) { mutableStateOf(false) }
    val saved = entry is SaveEntry.Existing
    val unreadable = entry == SaveEntry.Unreadable
    ReviewFrame {
        HomeWordmark(32, 360, 157)
        ReviewPlate(ReviewTone.Dark, rect(586, 205, 428, 36))
        CenterCaption("回营点灯 · 带上伙伴出发", 212, 21, ReviewInk.mint, width = 408)
        MotionGroup(index = 0, move = 44) {
            Action("开始", 332, CAMP_ACTION_Y, 210, 62, {
                val activeRun = (entry as? SaveEntry.Existing)?.profile?.run?.takeIf { it.active }
                if (activeRun != null) replaceRun = activeRun.id
                else failed = !onStart(null)
            }, ReviewTone.Gold, size = 24)
        }
        MotionGroup(index = 1, move = 44) {
            Action("继续", 574, CAMP_ACTION_Y, 210, 62, { failed = !onEnter(false) }, enabled = saved, size = 24)
        }
        MotionGroup(index = 2, move = 44) {
            Action("伙伴养成", 816, CAMP_ACTION_Y, 210, 62, { failed = !onOpenGrowth() }, enabled = !unreadable, size = 24)
        }
        MotionGroup(index = 3, move = 44) {
            Action("玩法说明", 1058, CAMP_ACTION_Y, 210, 62, { help = true }, size = 24)
        }
        MotionGroup(index = 3) {
            if (unreadable) {
                Action("存档无法读取 · 重试", 620, 420, 360, 44, { onRetry(); failed = false }, size = 21)
            } else if (failed) {
                ReviewPlate(ReviewTone.Dark, rect(620, 420, 360, 44))
                CenterCaption("存档未写入，请重试。", 427, 21, ReviewInk.warning)
            }
        }
    }
    ReviewPopup(Unit.takeIf { help }, onClose = { help = false }) { TitleGuide { help = false } }
    ReviewPopup(replaceRun, onClose = { replaceRun = null }) { runId ->
            ReviewPlate(ReviewTone.Dark, rect(455, 306, 690, 280))
            CloseAt(1072, 316, "关闭新挑战确认") { replaceRun = null }
            DisplayTitle("开始新挑战？", 333, 44)
            CenterCaption(if (restartFailed) "新挑战未保存，当前挑战仍可继续。"
                else "当前挑战将结束。", 406, 26)
            CenterCaption("永久金币和伙伴养成会保留。", 451, 22, ReviewInk.mint)
            // 按钮文案保持稳定；写入失败由正文反馈。
            Action("开始新挑战", 685, 509, 230, 57, {
                if (replaceRun == runId) {
                    if (onStart(runId)) replaceRun = null else restartFailed = true
                }
            }, ReviewTone.Gold, size = 26)
    }
}

/** 恢复 A06 双页手札：原画只画书页和手势，规则仍由原生文字呈现。 */
@Composable
internal fun ReviewLayout.TitleGuide(onClose: () -> Unit) {
    GameImage(R.drawable.review_guide, rect(184, 130, 1232, 635), crop = false)
    Caption("旅人手札", 271, 208, 21, ReviewInk.muted)
    DisplayTitle("玩法说明", 248, 57, 268, 482, androidx.compose.ui.text.style.TextAlign.Start)
    listOf("握住球", "挥手松开", "张手选招", "握拳释放").forEachIndexed { i, label ->
        Box(rect(if (i % 2 == 0) 269 else 498, if (i < 2) 470 else 616, 144, 31),
            contentAlignment = Alignment.Center) {
            ReviewPlate(ReviewTone.Paper, Modifier.fillMaxSize())
            Text(label, fontSize = type(21), color = ReviewInk.ink)
        }
    }
    Caption("操作与远征", 839, 217, 22, ReviewInk.muted)
    GameImage(R.drawable.review_title_guide_rules, rect(898, 347, 441, 223), crop = false)
    val rules = listOf(
        "投球" to "右手握拳抓住球，挥手并松开。",
        "出招" to "张开左手选招；挥右手蓄力，握拳释放。\n每回合恢复 2 豆。",
        "队伍" to "选 1–3 位伙伴，各带 3 招。\n伸手为猫充能，可援助治疗。",
        "远征" to "共七层。生命和遗物跨战保留。\n第四层领奖后、选下一关前可补给。",
    )
    rules.forEachIndexed { index, (name, rule) ->
        val y = 255 + index * 106
        Caption("0${index + 1}", 839, y, 24, ReviewInk.muted)
        Caption(name, 898, y, 28, ReviewInk.ink, bold = true)
        Caption(rule, 898, y + 43, 20, ReviewInk.ink, width = 456)
    }
    CloseAt(1336, 139, "关闭玩法说明", onClose)
}
