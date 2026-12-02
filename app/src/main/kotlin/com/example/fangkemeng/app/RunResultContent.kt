package com.example.fangkemeng.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.fangkemeng.R
import com.example.fangkemeng.model.CampaignMap
import com.example.fangkemeng.model.PlayerProfile
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.Text

/** R5 D04–D06。标题字样和结算物件取自稿件；金额只读取已持久化的结果。 */
@Composable
internal fun RunResultContent(profile: PlayerProfile, reason: RunResultReason, onReturnToCamp: () -> Unit) {
    val (label, wordmark, symbol) = when (reason) {
        RunResultReason.CLEARED -> Triple("通关", R.drawable.result_title_win, R.drawable.full_window_result_win)
        RunResultReason.DEFEATED -> Triple("战败", R.drawable.result_title_loss, R.drawable.full_window_result_loss)
        RunResultReason.ABANDONED -> Triple("已撤回", R.drawable.result_title_abandon, R.drawable.review_retreat_pack)
    }
    ReviewFrame {
        CampHeading("远征结算", "已完成 ${profile.run.completedCount}/${CampaignMap.DEPTHS} 层")
        MotionGroup {
        GameImage(symbol, rect(906, 228, 502, 415), crop = false)
        val titleWidth = if (reason == RunResultReason.ABANDONED) 447 else 298
        GameImage(wordmark, rect(72 + (544 - titleWidth) / 2, 201, titleWidth, 143)
            .semantics { contentDescription = label }, crop = false)
        Spacer(rect(90, 351, 148, 2).background(ReviewInk.gold))
        Spacer(rect(247, 348, 7, 7).rotate(45f).background(ReviewInk.gold))
        val progress = "已完成 ${profile.run.completedCount}/${CampaignMap.DEPTHS} 层"
        Caption(when (reason) {
            RunResultReason.DEFEATED -> "全队倒下 · $progress"
            RunResultReason.ABANDONED -> "远征提前结束 · $progress"
            RunResultReason.CLEARED -> progress
        }, 92, 374, 29)
        val carried = profile.run.settledGold
        Box(rect(90, 436, 485, 174).semantics(mergeDescendants = true) {
            contentDescription = "带回营地 $carried 金币"
        }) {
            ReviewPlate(ReviewTone.Dark, Modifier.matchParentSize())
            Caption("带回营地", 31, 38, 27, ReviewInk.mint)
            Caption(carried.toString(), 30, 67, 45, ReviewInk.gold)
            GameImage(R.drawable.review_coin, rect(192, 71, 49, 44), crop = false)
            Caption("已计入营地钱包 · 当前余额 ${profile.gold}", 32, 126, 21, ReviewInk.mint)
        }
        ReviewControl(onReturnToCamp, rect(91, 658, 365, 70), ReviewTone.Gold) { ink ->
            Text("‹", Modifier.align(Alignment.CenterStart).padding(start = d(20)).clearAndSetSemantics {},
                fontSize = type(28), color = ink)
            Text("返回营地", fontSize = type(28), color = ink)
        }
        }
    }
}
