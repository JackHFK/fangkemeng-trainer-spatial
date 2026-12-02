package com.example.fangkemeng.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.PokeColors
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.OptionDefaults

/** 营地只展示已保存的出战队伍；场景不接收点按或拖拽。 */
@Composable
internal fun CampHomeContent(
    profile: PlayerProfile, stateRevision: Int, onChallenge: () -> Unit, onManage: () -> Unit,
    onReturnToTitle: () -> Unit, feedback: String?,
    onAbandon: (() -> Unit)?,
    overlay: @Composable () -> Unit,
) {
    val run = remember(stateRevision, profile.run) { profile.run }
    val invalid = !run.active && PreparationDraft.validationIssue(profile, profile.party, profile.loadouts) != null
    val stateDetail = when {
        feedback != null -> feedback
        run.pendingRewardNode != null -> "第 ${run.completedCount} 层已胜 · 奖励还在"
        run.battle != null -> "第 ${run.layer} 层 · 当前战斗已保存"
        run.active -> "第 ${run.layer} 层 · 队伍与路线已保存"
        invalid -> "至少选 1 位伙伴，每位需有 3 招。"
        else -> "带上伙伴，穿过营门。"
    }
      Box(Modifier.fillMaxSize()) {
      ReviewFrame {
        CampHeading("营地", stateDetail)
        val challenge = when {
            run.active -> "继续挑战"
            invalid -> "调整队伍"
            else -> "开始挑战"
        }
        MotionGroup(0, move = 44) {
            Action(challenge, if (run.active) 332 else if (invalid) 574 else 453,
                CAMP_ACTION_Y, 210, 62, onChallenge, ReviewTone.Gold, size = 24)
        }
        if (!invalid) MotionGroup(1, move = 44) {
            Action("调整队伍", if (run.active) 574 else 695, CAMP_ACTION_Y, 210, 62, onManage, size = 24)
        }
        if (run.active) MotionGroup(2, move = 44) {
            Action("放弃挑战", 816, CAMP_ACTION_Y, 210, 62, { onAbandon?.invoke() }, enabled = onAbandon != null, size = 24)
        }
        MotionGroup(if (run.active) 3 else if (invalid) 1 else 2, move = 44) {
            Action("返回标题", if (run.active) 1058 else if (invalid) 816 else 937,
                CAMP_ACTION_Y, 210, 62, onReturnToTitle, size = 24)
        }
      }
        overlay()
      }
}

@Composable
internal fun partnerOptionColors() = OptionDefaults.optionColors(
    checkedContainerColor = PokeColors.MossPaper, checkedContentColor = PokeColors.Ink,
    unCheckedContainerColor = PokeColors.PaperDeep, unCheckedContentColor = PokeColors.Ink,
)
